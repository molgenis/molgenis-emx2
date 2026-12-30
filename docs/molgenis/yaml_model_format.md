# Define a data model in YAML

A YAML model describes the tables and columns of a MOLGENIS [schema](use_schema.md): what each
table holds, how tables refer to each other, how the forms look and which languages the labels
come in. You write it once, put it in git, and apply it to as many schemas as you like.

!> This guide describes a proposed format. No MOLGENIS release reads it yet. The `molgenis.csv`
format stays supported.

Every key is listed in the [YAML model reference](yaml_model_reference.md). The examples come from
[`yaml-examples/`](https://github.com/molgenis/molgenis-emx2/tree/master/docs/molgenis/yaml-examples).

## A complete model in one file

This model describes a small biobank: donors, and the samples they gave.

```yaml
# hello.yaml
formatVersion: 1
version: 1.0.0
description: A small biobank with donors and their samples.
tables:
  - name: Donors
    description: People who gave samples.
    unique:
      - id
    columns:
      - name: id
      - name: year of birth
        type: int
        validation: yearOfBirth > 1900 || 'Year of birth must be after 1900'
      - name: sex
        type: enum
        values: [female, male, unknown]
      - name: samples
        type: refback
        refTable: Samples
        refBack: donor
  - name: Samples
    description: Material stored in the biobank.
    unique:
      - id
    indexes:
      - [donor, collected]
    subtypes:
      - name: DNA
      - name: Tissue
    columns:
      - section: sample
        label: Sample
      - name: id
      - name: donor
        type: ref
        refTable: Donors
        required: true
      - name: collected
        type: date
      - name: material
        type: subtype_array
        values: [DNA, Tissue]
      - heading: storage
        label: Storage
        description: Where and how the sample is kept.
      - name: freezer
      - name: concentration
        subtype: DNA
        type: decimal
      - name: organ
        subtype: Tissue
        type: ontology
        refTable: Organs
navigation:
  - label: Biobank
    description: Donors and the samples they gave.
    tables:
      - name: Samples
        description: Find samples by material, donor or date.
      - name: Donors
```

Read it from the top:

- `formatVersion` is the version of this format. `version` is the version of your model.
- `tables:` lists the tables. Each table has a `name`, its `unique` columns and its `columns`.
- A column without a `type` is text on one line (`string`).
- The order of `columns:` is the order of the form.
- `section:` starts a page of the form. `heading:` starts a group on that page.
- `Samples` has two subtypes, `DNA` and `Tissue`. In the form, the user ticks them in the
  `material` field, and the columns of each ticked subtype appear.
- `Organs` is not defined anywhere. An `ontology` column creates its table when you apply the model.
- `navigation:` sets how the schema's start page groups its tables.

## What do you want to do?

- [Add tables and columns](#add-tables-and-columns)
- [Put a table in a file of its own](#put-a-table-in-a-file-of-its-own)
- [Say which columns identify a row, and add indexes](#say-which-columns-identify-a-row-and-add-indexes)
- [Arrange the form with sections and headings](#arrange-the-form-with-sections-and-headings)
- [Check values, fill them in, or hide a column](#check-values-fill-them-in-or-hide-a-column)
- [Refer to another table, an ontology or another schema](#refer-to-another-table-an-ontology-or-another-schema)
- [Give a table subtypes](#give-a-table-subtypes)
- [Translate the model](#translate-the-model)
- [Arrange the navigation](#arrange-the-navigation)
- [Import tables and columns from another model](#import-tables-and-columns-from-another-model)
- [Import a model from another GitHub repository](#import-a-model-from-another-github-repository)
- [Load data files that use other names](#load-data-files-that-use-other-names)
- [Rename or delete a table or column](#rename-or-delete-a-table-or-column)
- [Version a model and say which MOLGENIS it needs](#version-a-model-and-say-which-molgenis-it-needs)
- [Change a model that is in use](#change-a-model-that-is-in-use)
- [Move from molgenis.csv](#move-from-molgeniscsv)

## Add tables and columns

Add a map to `tables:` with a `name` and a `columns:` list. Add a map to `columns:` for each column.

```yaml
tables:
  - name: Donors
    description: People who gave samples.
    columns:
      - name: id
      - name: year of birth
        type: int
```

The column types are those of [columnType](use_schema.md#columntype), written in lowercase. To
choose how a record page shows a column, set `display`, such as `display: title`.

## Put a table in a file of its own

A large model reads better with one table per file. Move the table's map to a file of its own, and
name that file in `tables:` instead.

```yaml
# shared/Individuals.yaml
name: Individuals
description: Data, facts or figures about an individual.
unique:
  - id
columns:
  - name: id
  - name: year of birth
    type: int
```

```yaml
# shared.yaml
formatVersion: 1
version: 2.0.0
tables:
  - shared/Resources.yaml
  - shared/Individuals.yaml
  - shared/Processes.yaml
```

A string in `tables:` is the path of a table file, relative to the file that names it. A map is a
table written inline. You can mix both in one list. When you apply `shared.yaml`, MOLGENIS reads
every file it names. The model API takes and returns the one-file form only.

## Say which columns identify a row, and add indexes

`unique:` lists the columns whose values no two rows may share. The first entry is the primary key:
it identifies a row, and other tables refer to a row by it.

```yaml
    unique:
      - id
      - name
```

Here `id` is the primary key, and no two rows may have the same `name` either. When the values of
several columns are unique only together, write them as one list:

```yaml
    unique:
      - [part of clinical observation, clinical diagnosis]
```

A column can be in more than one entry. Here a sample is identified by its donor and number, and
no donor has two samples with the same barcode:

```yaml
    unique:
      - [donor, sample number]
      - [donor, barcode]
```

`indexes:` lists database indexes. They make a search on those columns faster. Each entry has the
same shape as in `unique:`. The order of the columns matters: an index on `[donor, collected]` helps
a search on `donor`, or on `donor` and `collected`, but not on `collected` alone.

## Arrange the form with sections and headings

The order of `columns:` is the order of the form. To move a column, move its line.

`section:` starts a new page of the form. `heading:` starts a group on the current page. Each
groups the columns after it, up to the next heading or section.

```yaml
      - section: sample
        label: Sample
      - name: id
      - heading: storage
        label: Storage
        description: Where and how the sample is kept.
      - name: freezer
```

To show a whole group only for some rows, set `visible` on the heading. It applies to every column
under it.

## Check values, fill them in, or hide a column

These keys take an expression. An expression names a column by its identifier: the name in camel
case, such as `yearOfBirth` for the column `year of birth`.

- `validation` checks a row. It returns `true` or `null` when the row passes. Any other value fails
  the row, and a text is shown as the error message:
  `validation: yearOfBirth > 1900 || 'Year of birth must be after 1900'`.
- `required` is `true`, or an expression that says when a value is required.
- `visible` says whether the column applies to the row. A column that does not apply is hidden in the
  form, and its value is cleared.
- `computed` gives a value that the server calculates and stores.
- `defaultValue` gives the value of a new row.

Apply refuses an expression that does not parse, or that names a column the table does not have.

## Refer to another table, an ontology or another schema

A reference column points to rows of another table. Name that table in `refTable`.

```yaml
      - name: donor
        type: ref
        refTable: Donors
```

| Type | Points to | The form shows |
|---|---|---|
| `ref` | one row | the options as a list, up to 20, with search for more |
| `radio` | one row | the same as `ref` |
| `select` | one row | a drop-down list with search |
| `ref_array` | several rows | the options as a list with check boxes, up to 20, with search for more |
| `checkbox` | several rows | the same as `ref_array` |
| `multiselect` | several rows | a drop-down list with search and check boxes |

The four types `select`, `radio`, `multiselect` and `checkbox` are `ref` and `ref_array` with
another form control. A later version will set the control with `input:` instead, and keep `ref`
and `ref_array` as the only reference types.

A `refback` column shows the rows of another table that point to this one. `refBack` names the
reference column on that table.

A `parts` column is a `refback` for rows that belong to this row, such as the diagnoses of one
clinical observation. The reference that points back must be required and part of the child
table's primary key. MOLGENIS then shows the child rows inside the parent, and gives them nested
URLs.

```yaml
  - name: diseases
    type: parts
    refTable: Disease history
    refBack: part of clinical observation
```

An `ontology` or `ontology_array` column points to an ontology table: a list of terms, such as
countries or diseases. If that table does not exist, apply creates it. Its terms are data: load them
as a CSV file, or list a folder of CSV files under `data:`.

Every ontology table has a `tags` column. To let a column offer only some of the terms, tag those
terms in the data, and name the tags in `ontologyTags:`:

```yaml
  - name: country of residence
    type: ontology
    refTable: CatalogueOntologies.Countries
    ontologyTags: [europe]
```

To point to a table in another schema, write `Schema.Table`. Declare that schema under
`additionalSchemas:`, by the path of its model file or inline. Apply creates it if it does not exist,
and never changes it after that.

```yaml
additionalSchemas:
  CatalogueOntologies: catalogue-ontologies.yaml
```

## Give a table subtypes

Use subtypes when the rows of a table share most of their columns, but some rows need columns that
others don't. A catalogue describes resources. Every resource has a name, a website and a
description. A cohort study also has a number of participants. A network also has a list of member
collections. One collection can be a cohort study and a clinical trial at once.

Without subtypes you have two poor choices. One table for everything shows every column on every
row, and fills the form with fields that don't apply. One table per kind repeats the shared columns
in each table, and a collection that is both a cohort study and a trial needs a table of its own.

With subtypes, the shared columns are defined once on the table, and each subtype adds its own.
A pick column lets the user choose the subtypes of a row:

```yaml
name: Resources
abstract: true
subtypes:
  - name: Networks
  - name: Collections
  - name: Cohort study
    extends: Collections
  - name: Clinical trial
    extends: Collections
columns:
  - name: id
  - name: name
  - name: kind
    type: subtype
    values: [Networks, Collections]
  - name: members
    subtype: Networks
    type: ref_array
    refTable: Collections
  - name: design
    subtype: Collections
    type: subtype_array
    values: [Cohort study, Clinical trial]
  - name: number of participants
    subtype: Cohort study
    type: int
  - name: phase
    subtype: Clinical trial
    type: enum
    values: [I, II, III, IV]
```

In the form, the user picks `Collections` in `kind`, and `design` appears. The user ticks
`Cohort study` and `Clinical trial` in `design`, and `number of participants` and `phase` appear.

- A `subtype` column allows one of its `values` per row. `kind` makes a resource a network or a
  collection, never both.
- A `subtype_array` column allows any combination of its `values`.
- A pick column marked `subtype: X` picks among the subtypes that extend `X`, and shows only on rows
  of `X`. A table can have several pick columns.
- A user can also start a record from a subtype, and gets the subtypes it extends with it. A record
  started from `Cohort study` is also a `Collections` row and a `Resources` row.
- `abstract: true` says that no record can start from that table or subtype. Above, every resource
  is a network or a collection, never just a resource.
- A subtype needs no columns. It can say only what kind of row it is, and get columns later.
- When the user removes a subtype from a row, the form warns, and the values of that subtype's
  columns are deleted.
- Each subtype is also a table that other tables can refer to. `members` above has
  `refTable: Collections`.

You don't have to use subtypes. A `visible` expression on a column still shows or hides it by the
value of another column. Subtypes are worth it when a group of columns belongs to one kind of row,
and other tables should be able to refer to that kind.

### Pick subtypes from an ontology

When the kinds of a row are terms in an ontology, the ontology column can be the pick column. The
catalogue example picks the type of a collection from the `Resource types` ontology:

```yaml
# shared/Resources.yaml, shortened
subtypes:
  - name: Collections
  - name: Cohort study
    extends: Collections
  - name: Biobank
    extends: Collections
  - name: Data source
    extends: Collections
    abstract: true
  - name: Registry
    extends: Data source
  - name: Health records
    extends: Data source
columns:
  - name: type
    subtype: Collections
    type: ontology_array
    refTable: CatalogueOntologies.Resource types
  - name: registry or health record type
    subtype: Data source
    type: ontology_array
    refTable: CatalogueOntologies.Datasource types
```

- An ontology column is a pick column when its terms name subtypes. A term switches on the subtype
  with its own name, or with the name of one of its tags.
- The column offers only terms that switch on a subtype, so every type a user can pick is a subtype.
- `Registry` and `Health records` share a column through their parent `Data source`. Its
  `abstract: true` keeps `Data source` itself out of the choice.

## Translate the model

The texts in the model file are the default language. For each other language, write one file, and
name it under `translations:`.

```yaml
translations:
  nl: translations/shared.nl.yaml
```

A translation file maps names to texts. A name can be the name of a table, a subtype, a column, a
heading, an ontology table or an ontology term.

```yaml
# translations/shared.nl.yaml
Resources:
  label: Bronnen
end year:
  label: Eindjaar
  description: Het jaar waarin de verzameling van gegevens stopte.
Netherlands:
  label: Nederland
```

One entry translates every element with that name, in every table. A model that imports another
model gets that model's translations with it. When a name is missing from a file, the default text
shows.

When one name needs two translations, give one of the elements a `token:`, and translate that token
instead of the name.

## Arrange the navigation

`navigation:` lists groups of tables. Each group has a label, an optional description and its
tables, and each table can have its own description.

```yaml
navigation:
  - label: Data collections
    description: Cohorts, registries, trials and other collections of health data.
    tables:
      - name: Collections
        description: Search all collections by population, design and country.
      - name: Networks
```

A table that no group names is not in the navigation. It still opens by its URL. Without
`navigation:`, the navigation shows every table.

A subtype is in the navigation only when a group names it, as `Collections` and `Networks` above.
The table it belongs to shows the rows of every subtype.

## Import tables and columns from another model

A catalogue and a patient registry often share tables, such as resources, individuals and
diagnoses. Define those once, in one model, and let each model import what it needs.

`imports:` names the model to import from. A table with the name of an imported table takes from it.

To take a whole table, name it and nothing else:

```yaml
imports: [shared.yaml]
tables:
  - name: Disease history
```

To take a whole table and add your own columns, write `'*'` where the imported columns go:

```yaml
  - name: Resources
    columns:
      - '*'
      - name: child networks
        subtype: Networks
        type: ref_array
        refTable: Networks
```

To take some of the columns, list them by name, in the order you want them in the form:

```yaml
  - name: Individuals
    columns:
      - id
      - year of birth
      - country of residence
```

To use an imported column in a table of your own, write the table and the column:

```yaml
  - name: Hospitals
    unique:
      - name
    columns:
      - name: name
      - Resources.website
      - Resources.countries
```

`subtypes:` works the same way as `columns:`. Leave it out to take every subtype. When you list
subtypes, list the subtypes they extend too.

- A name takes the imported definition as it is. You cannot change it where you take it.
- Take every column of the table's `unique` entries.
- A map defines a column of your model only, such as `child networks` above.
- To have your own version of an imported column, leave the imported one out, and define yours with
  the same name.

`catalogue.yaml` and `registry.yaml` in the examples both import `shared.yaml`.

## Import a model from another GitHub repository

Several sites often build on one shared model. A consortium keeps the shared tables in its own
GitHub repository and publishes releases. Each site keeps its own model in its own repository, and
imports the shared model from a release.

Declare the repository and release under `sources:`, with a short prefix. Then use the prefix in
`imports:`:

```yaml
# registry.yaml, in the site's own repository
sources:
  shared: https://github.com/example/models@v2.0.0/
imports: [shared:shared.yaml]
tables:
  - name: Individuals
    columns:
      - id
      - year of birth
  - name: Hospitals
    unique:
      - name
    columns:
      - name: name
```

- The prefix `shared` stands for the repository `example/models` at the release tag `v2.0.0`.
  `shared:shared.yaml` is the file `shared.yaml` in that release.
- A prefix pins a release tag, never a branch or a commit. A release never changes, so a model that
  applied once applies the same way again.
- Every file of the model can use the prefix. A file that the release imports with a relative path
  comes from the same release.
- A path without a prefix is a file in the repository of the file that names it. So every table and
  column has one origin: a repository, a release and a path.
- Taking works as in [Import tables and columns from another model](#import-tables-and-columns-from-another-model).
  `Individuals` above comes from the shared release, and `Hospitals` from the site's repository.

To upgrade to a newer release, change the tag on the one `sources:` line and apply the model again.
Everything the model takes from the release then comes from the new release. Apply reports an error
when the new definitions do not fit the data in the schema.

To keep your own version of a shared column, leave the shared one out and define yours with the same
name. Its origin is then your repository, and an upgrade does not overwrite it.

To change the shared model itself, propose the change in the shared repository, as a pull request.
Its maintainers merge it and publish a new release, and each site upgrades when it is ready.

## Load data files that use other names

`aliases:` lists other names for a table or a column. A CSV header or a sheet name that matches an
alias loads into that table or column. Aliases act only when data loads.

```yaml
  - name: alternate ids
    type: string_array
    aliases: [other ids]
```

## Rename or delete a table or column

To rename, give the new name and put the old name in `oldName:`. Apply renames the column and keeps
its data. If no column has the old name, apply does nothing.

```yaml
      - name: date of birth
        oldName: birthdate
```

To delete, keep the entry and add `drop: true`. Apply deletes the column and its data.

```yaml
      - name: legacy code
        drop: true
```

Both keys work on tables too. Export never writes them, so remove them from the model once every
schema has the change.

## Version a model and say which MOLGENIS it needs

```yaml
id: https://example.org/models/catalogue
version: 5.1.0
requires:
  emx2: ">=12.0.0"
```

- `version` is semver. Apply refuses a version lower than the one the schema has.
- `id` names the model. It is required for a template.
- `requires` names the MOLGENIS versions the model works on. Apply checks it before it changes
  anything.

## Change a model that is in use

Apply makes the schema match the model.

- Apply adds the tables and columns the model names, and updates every attribute that differs.
- A table or column that the model leaves out stays as it is, with its data.
- Apply deletes or renames only where the model says `drop: true` or `oldName:`.
- Run a dry run first to see the plan. Applying the same model twice gives an empty plan.

## Move from molgenis.csv

| `molgenis.csv` | YAML |
|---|---|
| Row order sets the column position. | The order of `columns:` sets the position. |
| `key=1` and `key=2` per column. | `unique:` on the table. The first entry is the primary key. |
| `tableExtends` and `tableType`. | `subtypes:` with `extends:`, and the column marker `subtype:`. |
| A `profiles` column tags tables and columns. | A model imports another model and takes what it needs. |
| Lists in one cell, separated by commas. | YAML lists: `values: [a, b]`. |
| `label:nl` header. | A translation file per language. |
| `refSchema` and `refTable`. | `refTable: Schema.Table`. |
| `oldName` and `drop`. | The same keys, with the same effect. |
