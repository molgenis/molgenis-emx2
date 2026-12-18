# OMOP scripts

`tools/omop` holds two scripts: `omop-to-userfriendly` and `omop-to-catalogue`.
It turns a schema made with the OMOP_CDM_V5_4 profile into a derived schema that researchers can filter.
A visit holds its measurements, observations, conditions, drugs, procedures and devices as columns.
The derived schema is the truth for its data and its model after the script has run.

Each run reads the OMOP schema and checks that it is CDM v5.4.
Then it builds one zip, creates the target schema when it does not exist, and posts the zip once to it.
A refusal ends the run in ERROR before the first write, and the target stays as it was.
The output file of the run is its report.

## Before the first run

1. An admin creates a schema with the OMOP_CDM_V5_4 profile, with or without demo data.
   That also adds the script rows to the `Scripts` table of `_SYSTEM_`, and replaces them with the version that ships in the server.
   The script text is `from omop.job import main`, then `main()`, and the extra file is `omop.zip`.
2. An admin loads the data and the vocabulary tables into that schema.
   The script reads the tables `concept` and `concept_relationship` of the vocabulary.
3. The server needs access to PyPI. Every run installs its dependencies from there.
4. The server needs Python 3.9 or newer as `python3`.
5. The script needs memory. On about one million facts it peaked at 3.3 GB.

## Run it

Only an admin starts a script on demand.
In the tasks app, find the row `omop-to-userfriendly` and type its parameters in the parameter field:

```
--source OMOP_CDM_V5_4 --target omop_derived
```

`--source` names the OMOP schema and `--target` names the schema to write.
The run creates the target, empty, when it does not exist.
A `POST /api/scripts/omop-to-userfriendly` with the same text as its body does the same.
The run acts as the user who starts it, through `MOLGENIS_TOKEN` and `MOLGENIS_URL`.
That user needs to read the OMOP schema and to create or edit the target schema.
The run shows up as a row of the table `Jobs` in `_SYSTEM_`.
The report is the file in its `output` column, and `GET /api/tasks/<id>/output` returns it.

To run the row on a schedule, fill in `cron`, for example `0 3 * * *`, and fill in `cronUser`.
A cron run gets a token only when an admin or the `cronUser` last changed the row.
A run without a token fails on its first call to the API.
A cron run has no parameter field, so put the parameters in the script text: `main(["--source", "OMOP_CDM_V5_4", "--target", "omop_derived"])`.

## omop-to-catalogue

This script describes an OMOP schema in a data catalogue.
Run it from the tasks app like the first script, with the same parameters.
`--target` names the catalogue schema. When it does not exist, the run creates it from the `DATA_CATALOGUE` template.
The run writes these rows, and a second run updates them and keeps every field that the script does not write:

- One `Resources` row of class `Collections`. Its `id` is the source schema name, its `name` is `cdm_source_name`, its `type` is `Health records`, and `hricore` is false.
  Its `description` is `source_description`, left out when empty.
- One `Organisations` row for `cdm_holder`, the `publisher` of the resource. A `cdm_source` without a holder gives no such row.
- One `Tables` row per event table that holds facts.
- One `Variables` row per concept that the facts use, except concept 0, in the `Tables` row of its event table.
  Its `name` follows the column-name rule of `omop-to-userfriendly`, its `label` is the full concept name, and its `ontology term URI` is the Athena address.
  Its `format` follows the value field that most of its facts use: `decimal`, `categorical` or `string`, and `boolean` for a fact without a value.

The report lists `written,<table>,rows,<count>` per table.
The run refuses what `omop-to-userfriendly` refuses: a source that is not CDM v5.4, and a fact whose concept is in no row of `concept`.

## What a run of omop-to-userfriendly does

The model and the data come from the OMOP schema, so the derived schema always follows the data it holds.

- A **visit column** holds the value of one concept for one visit, for example `Systolic blood pressure`.
  A concept gets a column when at least half of its facts fit their visit.
  A fact fits when it is the only fact of its concept in the visit, its date is the visit start date, its person is the visit's person, and its type, unit and value field are those of the column.
  Visit columns sit under a heading per LOINC panel, or under `Other`.
- A **multiselect** holds the concepts of facts without a value, per event table and type concept.
  The multiselects are `Conditions`, `Drugs`, `Procedures`, `Devices`, `Observations` and `Measurements`, under the heading `Facts without value`.
  An event table with two or more type concepts gets one multiselect per type, named with the type concept id, such as `Observations 32817`.
  The multiselects use the ontologies `conditions`, `drugs`, `procedures`, `devices`, `observations` and `measurements`.
  The `label` of a visit column is the full concept name, and a verbatim column keeps the `description` of the CDM model.
- A **subtable** keeps the facts that do not fit, under the name of their OMOP table and with their OMOP id.
  It keeps every field of the fact.
  A fact that another table references by id, a fact with concept 0 and a fact with its own `*_event_id` always go to the subtable.
- Every other table of the CDM stays as it is, except the vocabulary tables.
  The derived ontologies hold the concepts that the data references, so the vocabulary tables are not kept.
- Every column carries its OMOP mapping in `semantics`: `athena:<concept id>` first, then `omopUnit`, `omopType` and `omopField`.
  The schema setting `semantic_prefixes` holds the defaults and the four OMOP prefixes, because a custom setting replaces the defaults.

A second run is a normal upload.
It overwrites edits that were made in the derived schema, and it deletes nothing.
A column that a later run no longer builds stays in the derived schema with its old values.
A multiselect that gets a second type concept is added under a new name, and the old one stays.

## Read the result

The output file is a CSV without a header. Each line is `<kind>,<table or column>,<field or reason>,<count>`.

| Kind      | Second field                  | Third field                   | Count                                                      |
|-----------|-------------------------------|-------------------------------|------------------------------------------------------------|
| `kept`    | event table                   | `column`, `multiselect`, `subtable` | facts in that place                                  |
| `partial` | visit column or multiselect   | event table                   | facts of that column that went to the subtable             |
| `unfit`   | `<event table>.<concept id>`  | why the facts did not fit     | facts                                                      |
| `dropped` | event table                   | field                         | values of fitting facts that no column keeps               |
| `nulled`  | table                         | column                        | keys that named no row and were set to null                |

A key that names no row is set to null in a nullable column.
In a required column it ends the run, and the message names the table, the column and the id.

The run ends in ERROR in these cases:

- `cdm_source` holds no row, more than one row, or a `cdm_version` that does not start with `5.4` or `v5.4`.
- A required key names no row.
- The visit table would pass the Postgres limit of 1600 columns. This is a known limitation.
- A fact that fits a visit names a concept that is in no row of `concept`.
- `MOLGENIS_URL` or `OUTPUT_FILE` is not set.
- The server refuses a request.

## Test

```
pip install './tools/omop[test]'
python -m pytest tools/omop
```

The tests need no server.
The Java test `OmopScriptsRunTest` in `molgenis-emx2-webapi` runs the job through the task service.
