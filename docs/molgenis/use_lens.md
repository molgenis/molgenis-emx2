# Lens queries

[Lens](https://github.com/samply/lens) is a search page where researchers pick filters and see counts of patients and samples. EMX2 can answer these queries for any schema. You write a mapping in YAML that says which column stands behind each Lens filter, and you save it in the schema setting `lens_config`. Lens or any other client then sends its query to `POST /[schema]/api/lens`.

The first half of this page takes you from a schema to a working query. The second half is the [reference](#reference).

## Set up your first query

The steps use a database made from the template `PATIENT_REGISTRY` with example data, so you can compare your numbers with ours. See [Databases](use_database.md) to create one. With your own schema, use your own table and column names.

### Before you start

You need the following:

- the **Manager** role on the schema, to change its settings
- a [token](use_tokens.md), to send requests as yourself
- a terminal with `curl`

Set these three variables. Write a space in a schema name as `%20`.

```bash
export SERVER=https://molgenis.example.org
export SCHEMA=registry
export TOKEN=paste-your-token-here
```

### 1. Find your patient table and your sample table

Ask the server for the tables and columns of your schema. The **Schema** app shows the same.

```bash
curl -s "$SERVER/$SCHEMA/api/graphql" -H "x-molgenis-token: $TOKEN" \
  -d '{"query":"{_schema{tables{name inheritName columns{name columnType key refTableName refBackName}}}}"}'
```

You should see a list of tables with their columns. A column with `key` 1 is part of the primary key, and a table with two or more such columns has a composite key. Note two things:

- The table with one row per patient. In the patient registry it is `Individuals`.
- The table with one row per sample, and the column in it that points to the patient. In the patient registry it is `Samples` with the column `individuals`. `Samples` inherits that column from `Materials`.

To filter patients on their samples, the patient table also needs a refback to that column. In the patient registry it is `materials`. You do not name the refback in the mapping, because the server finds it.

If you have no samples, leave out the `specimen` block in the next steps.

### 2. Save a mapping with only the tables

Make a file `lens_config.yaml` with this content:

```yaml
patient:
  table: Individuals
specimen:
  table: Samples
  patient: individuals
```

Save it in the schema setting. In the browser, open **Settings** of your schema, then the tab **Advanced settings**. Click the plus icon, enter the key `lens_config`, paste the YAML as the value, and click **Create Setting**.

From the terminal, this command does the same. It needs `jq`. Run it again after each change to the file.

```bash
jq -Rs '{query:"mutation($s:[MolgenisSettingsInput]){change(settings:$s){message}}",variables:{s:[{key:"lens_config",value:.}]}}' lens_config.yaml |
  curl -s "$SERVER/$SCHEMA/api/graphql" -H "x-molgenis-token: $TOKEN" -d @-
```

You should see `"message" : "Meta update success"`. Saving does not check the mapping. The next query does.

### 3. Count everything

An empty query counts all patients and all their samples.

```bash
curl -s "$SERVER/$SCHEMA/api/lens" -H "x-molgenis-token: $TOKEN" \
  -d '{"operand":"OR","children":[]}'
```

You should see:

```json
{"stratifiers":{},"totals":{"patient":23,"specimen":46}}
```

The names under `totals` are the names of your blocks. Compare the numbers with the row counts of your two tables:

```bash
curl -s "$SERVER/$SCHEMA/api/graphql" -H "x-molgenis-token: $TOKEN" \
  -d '{"query":"{Individuals_agg{count} Samples_agg{count}}"}'
```

You should see 23 and 46. In this request, write a table name without its spaces: `Disease history` becomes `DiseaseHistory`. A new database with example data loads in the background, so wait if you see `0`.

If you see an error instead, look it up in [Errors](#errors).

### 4. Add a filter and a stratifier

A filter narrows the count. A stratifier splits the count per value, which Lens draws as a chart. Change the file to this and save it again:

```yaml
patient:
  table: Individuals
  filters:
    gender:
      path: gender at birth
      values:
        male: assigned male at birth
        female: assigned female at birth
  stratifiers:
    gender: { path: gender at birth }
specimen:
  table: Samples
  patient: individuals
```

`gender` is the name that Lens sends. `path` is the column behind it. `values` translates a Lens code to the term in your data.

Run the empty query again:

```json
{"stratifiers":{"gender":{"assigned indeterminate at birth":1,"assigned unspecified at birth":1,"female":8,"male":12}},"totals":{"patient":23,"specimen":46}}
```

Terms with a code appear under the code. Terms without a code appear as they are. The values add up to 22, not 23, because one patient has an empty `gender at birth`.

Now filter on a value:

```bash
curl -s "$SERVER/$SCHEMA/api/lens" -H "x-molgenis-token: $TOKEN" \
  -d '{"key":"gender","type":"EQUALS","value":"female"}'
```

```json
{"stratifiers":{"gender":{"female":8}},"totals":{"patient":8,"specimen":14}}
```

The query found 8 female patients, and `specimen` counts their 14 samples.

### 5. Follow a path to another table

Often the value is not in the patient table. A path then names one column per step, with a dot between them. For the diagnosis code in the patient registry, the steps are:

| Step | Column | Kind | Takes you to |
| ---- | ------ | ---- | ------------ |
| 1 | `processes` in `Individuals` | refback | the rows of `Processes` that point to this patient |
| 2 | `diseases` in `Clinical observations`, a subtable of `Processes` | refback | the rows of `Disease history` of that observation |
| 3 | `clinical diagnosis` in `Disease history` | ontology | the term in `Diseases` |
| 4 | `code` in `Diseases` | string | the value to compare |

Add the filter under `patient`, `filters`:

```yaml
    diagnosis: { path: processes.diseases.clinical diagnosis.code }
```

Save, then query:

```bash
curl -s "$SERVER/$SCHEMA/api/lens" -H "x-molgenis-token: $TOKEN" \
  -d '{"key":"diagnosis","type":"EQUALS","value":"145"}'
```

```json
{"stratifiers":{"gender":{"female":2}},"totals":{"patient":2,"specimen":7}}
```

To find a path in your own schema, start at the table of the block and use the output of step 1. See [Paths](#paths) for the rules.

### 6. Give other people access

Add the user in **Settings**, tab **Members**. The [role](#roles-and-privacy) decides how exact the numbers are. A user with the role Aggregator or Range cannot read rows, only counts.

If your ontology terms live in another schema, give the user a role on that schema too.

The user then creates a [token](use_tokens.md) for their client. Run the query of step 3 with that token to see what they see.

### 7. Add the other filters and connect Lens

Add one key at a time and test each with a query. The key must be the key that your Lens search page uses, and the codes under `values` must be the codes that it sends. The [patient registry example](#patient-registry-example) shows more kinds of keys.

Then point the client that sends the Lens queries to `$SERVER/$SCHEMA/api/lens`. See [Request](#request) for what it must send. A web page on another host cannot call the endpoint from the browser, so the request has to come from a server.

## Reference

### Request

`POST /[schema]/api/lens`

The body is plain JSON, not base64. It is the query itself, or an object with the query in the field `ast`. These two bodies are equal:

```json
{"operand":"OR","children":[]}
```

```json
{"ast":{"operand":"OR","children":[]}}
```

Sign in as on every other EMX2 API: with a session, with the header `x-molgenis-token`, or with `Authorization: Bearer <token>`. A request from a browser page on another host is refused.

The answer has this form:

```json
{"stratifiers":{"gender":{"female":8}},"totals":{"patient":8,"specimen":14}}
```

### Query

A query is a tree of groups and criteria.

```json
{
  "operand": "AND",
  "children": [
    { "key": "gender", "type": "EQUALS", "value": "female" },
    {
      "operand": "OR",
      "children": [
        { "key": "diagnosis", "type": "EQUALS", "value": ["145", "C50.9"] },
        { "key": "sample_kind", "type": "EQUALS", "value": "Serum" }
      ]
    }
  ]
}
```

- A group has `operand` and `children`. The operand is `AND` or `OR`. Groups nest to any depth. `NOT` and `XOR` are refused.
- A criterion has `key`, `type`, and `value`. The type is `EQUALS` or `BETWEEN`. Other fields, such as `system`, are ignored.
- The value of `EQUALS` is a string or a list of strings. A list matches any of its values. Send numbers and booleans as strings, for example `"180"` and `"true"`.
- The value of `BETWEEN` is an object with `min`, `max`, or both. Both ends are included. A `min` above the `max` matches nothing.
- An empty group inside a query is ignored. A query that is only an empty group counts everything.

A value that your data does not know matches nobody. It is not an error, and the other values in the same list or `OR` still count.

### Mapping

The setting `lens_config` holds YAML. Each top-level block gives one number under `totals`, under the name of the block. Lens reads the names `patient` and `specimen`.

| Key | Where | Meaning |
| --- | ----- | ------- |
| `table` | block | The table whose rows the block counts. Required. |
| `patient` | block | The column that points to the patient table. Its type is `ref`, `select`, `radio`, `ref_array`, `multiselect`, or `checkbox`. If the block has `filters`, the patient table needs a refback to this column. |
| `filters` | block | Entries of the form `key: { path: ... }`, for selecting. The `key` is the name that Lens sends. |
| `stratifiers` | block | Entries of the same form, for counting per value. |
| `path` | filter, stratifier | One column name, or several with dots between them. It starts in the table of the block. Required. |
| `type` | filter, stratifier | `age` or `position`. Leave it out for all other keys. |
| `columns` | position filter | The six columns of the variant table. See [Genomic positions](#genomic-positions). |
| `values` | filter, stratifier | Lens code to one term or a list of terms. |
| `groupSize` | stratifier | The number of years in one group. For an age or a period only. 1 or more. See [Ages and periods](#ages-and-periods). |

Every table in the mapping needs a primary key. Exactly one block has no `patient` key. That block counts the patients, and its `table` is the patient table. A filter name is unique in the whole mapping, and so is a stratifier name. A filter and a stratifier can share a name.

Table and column names are written as in the schema, with their spaces and capitals. These are the names, not the identifiers: `date of birth`, not `dateOfBirth`. Unknown YAML keys are errors, and so are duplicate keys. Indent with spaces.

### Patient registry example

This mapping fits the template `PATIENT_REGISTRY`.

```yaml
patient:
  table: Individuals
  filters:                     # Lens key -> column, to select
    gender:
      path: gender at birth
      values: { male: assigned male at birth, female: assigned female at birth }
    diagnosis: { path: processes.diseases.clinical diagnosis.code }
    donor_age: { path: date of birth, type: age }
    genomic_position:
      path: analyses.variant interpretations.variant
      type: position
      columns:
        build: genomic assembly id
        chromosome: chromosome
        start: start position
        stop: stop position
        ref: reference allele
        alt: alternate allele
  stratifiers:                 # Lens key -> column, to count per value
    gender: { path: gender at birth }
    diagnosis: { path: processes.diseases.clinical diagnosis.code }
    age_at_diagnosis: { path: processes.diseases.age at diagnosis, groupSize: 10 }
specimen:
  table: Samples
  patient: individuals         # column that points to the patient
  filters:
    sample_kind: { path: sample type }
  stratifiers:
    sample_kind: { path: sample type }
```

A longer mapping for the same template has all the filters of the BBMRI sample locator, with their codes: [bbmri-lens-config.yaml](https://github.com/molgenis/molgenis-emx2/blob/master/backend/molgenis-emx2-webapi/src/test/resources/org/molgenis/emx2/web/lens/bbmri-lens-config.yaml).

### Paths

A path starts at the table of its block. Every step except the last is a column that leads to another table:

| Column type | The next step is a column of |
| ----------- | ---------------------------- |
| `ref`, `select`, `radio` | the referenced table |
| `ref_array`, `multiselect`, `checkbox` | the referenced table, once for each referenced row |
| `refback` | the table whose rows point back to this row |
| `ontology`, `ontology_array` | the ontology table, for example to reach `code` |

A path can have any number of steps. It can also use a column that only a subtable has: name the column as if the parent table had it. If two or more subtables of one table each declare a column with that name, the mapping is refused.

The last column holds the value to compare:

- A text, number, boolean, date, or period column, or an array of these, compares the stored value. With an array, one element has to match.
- An ontology column compares the term name. Child terms are not included: a filter on `H35` does not match a patient with `H35.9`. List every term that you want under `values`, or let Lens send them.
- A reference to a table with a single key column compares that key.

A path cannot end in a `refback`, file, or heading column, or in a reference to a table with a composite key. Add a step to a column of that table instead. A column name with a dot cannot be used in a path.

A stratifier counts per value, so its last column must have a limited set of values:

- an ontology column, or a column of the ontology table such as `code`
- a reference to a table with a single key column
- a boolean or enum column
- a period column, or a date column with `type: age`
- any other date or datetime column. It gives one value per year, such as `2020-01-01,2021-01-01`, where the last date is not included
- a number column of the table of the block, or a number column with [`groupBreaks`](use_schema.md#groupbreaks)

A text column cannot be a stratifier. To count per value of a text, change the column to an ontology.

A patient can reach several rows along one path. The patient matches when at least one of them has the value. Two criteria can match on different rows: a diagnosis code and an age at diagnosis can come from two diagnoses of the same patient.

For example, a path through a `ref_array` column `homes` to a column `climate`:

```yaml
    climate: { path: homes.climate }
```

### Values and codes

`values` translates the codes that Lens sends to the terms in your data.

```yaml
    sex:
      path: sex
      values:
        F: woman
        M: [man, boy]
        unknown: [null]
```

- A code lists one term or several terms.
- `null` in a list stands for an empty column. Write `[null]`, because a bare `null` is refused. In a filter, `null` works only on a path of one column. In a stratifier it works on every path, and a patient is empty only when no row on the path has a value.
- A value from Lens without a code is compared as it is. Comparison is exact, with capitals.
- Put quotes around a term that holds a comma, a colon, or a bracket.

A stratifier returns the code of a term, or the term itself when no code lists it. If two codes list the same term, the first code counts. If your data holds a term that is spelled like one of your codes, list that term under the code too. Otherwise the stratifier counts it there, but the filter does not find it. A stratifier without `values` uses the `values` of the filter with the same name in its block. On an age, a date, or a number with `groupBreaks`, a stratifier uses only a code that lists `null`.

The stratifier does not take the `type` of that filter. For a date of birth, write `type: age` on the stratifier too. Without it, the stratifier returns years of birth.

### Request types per key

| Last column | `type` in the mapping | Request types | Value |
| ----------- | --------------------- | ------------- | ----- |
| text, number, boolean, ontology | none | `EQUALS` | string or list of strings |
| reference: `ref`, `select`, `radio`, `ref_array`, `multiselect`, `checkbox` | none | `EQUALS` | the key of the referenced row |
| datetime, datetime array | none | `EQUALS` | `YYYY-MM-DDTHH:MM:SS` |
| date, date array | none | `EQUALS`, `BETWEEN` | dates as `YYYY-MM-DD` |
| date, date array | `age` | `BETWEEN` | whole years |
| period, period array | none | `BETWEEN`, or `EQUALS` on a code that lists only `null` | whole years |
| reference to a variant table | `position` | `EQUALS` | a [position](#genomic-positions) |

A number column takes no `BETWEEN`. To filter an age on a range, map a date column with `type: age` or a period column.

A datetime matches only the exact stored moment, so `2024-03-15` matches midnight and no other time of that day. A time zone in the value is ignored.

Whole years run from 0 to 1000. In `BETWEEN` they are JSON numbers, not strings:

```json
{ "key": "donor_age", "type": "BETWEEN", "value": { "min": 30, "max": 45 } }
```

### Ages and periods

Ages and periods count in completed years. A maximum of 40 includes 40 years and 11 months, and excludes 41 years. `type: age` computes the age today from a date, such as a date of birth. A period counts the years of its years and months, without its days. So `P23M` is 1 year, and `P7300D` is 0 years. Store an age in years and months.

A stratifier on an age or a period returns one value per completed year. With `groupSize`, it returns the first year of each group. With `groupSize: 10`, the value `40` stands for 40 to 49 years. The last value stands for all higher ages. With `groupSize: 10` that is `120`, for 120 years and older.

Users below Viewer see a stratifier on a period only when the schema declares the same groups with [`groupBreaks`](use_schema.md#groupbreaks). For `groupSize: 10` that is `P10Y,P20Y`, and so on up to `P120Y`. The patient registry declares these for `age at diagnosis`.

### Genomic positions

A position filter needs a path that ends in a column that refers to your variant table, and the names of six columns in that table:

```yaml
    genomic_position:
      path: analyses.variant interpretations.variant
      type: position
      columns:
        build: genomic assembly id
        chromosome: chromosome
        start: start position
        stop: stop position
        ref: reference allele
        alt: alternate allele
```

All six are required. `build` and `chromosome` are string, text, ontology, or reference columns. `start` and `stop` are `int` or `long` columns. `ref` and `alt` are string or text columns. A position cannot be a stratifier.

The researcher types one text value. Each form takes an optional `build:` in front.

| Form | Matches a variant that | Example |
| ---- | ---------------------- | ------- |
| `chr:pos` | overlaps the position | `20:2447951` |
| `chr:pos-end` | overlaps the range | `chr20:2447952-2447955` |
| `chr:pos:ref:alt` | starts at the position and has these bases | `hg19:20:2447951:C:G` |

- Positions count from 1, in the request and in your data. The stop position is included.
- A variant without a stop ends at its start.
- All parts match on one variant.
- A request can start the chromosome with `chr`, in any case. The stored value is the chromosome with or without a lower-case `chr`, with letters in capitals: `20`, `chr20`, `X`, or `chrX`.
- Reference and alternate bases ignore case. They can hold letters, `*`, `.`, and `-`.
- Without a build, the query searches all builds.
- `GRCh37` equals `hg19`, and `GRCh38` equals `hg38`. A request for `hg19` or `GRCh37` finds the stored values `GRCh37`, `hg19`, and `GRCh37.p1` to `GRCh37.p20`. Build 38 works the same way. A request with a patch, such as `GRCh37.p13`, finds only that patch.

These give a count of 0 and no error:

- a build name that your data does not use
- `chrM` in the request when your data says `MT`, or the reverse
- a stored lower-case `x`, or a stored `grch38`

> **Warning:** if you also serve this data with the [EMX2 Beacon](dev_beaconv2.md), know that the Beacon compares the same start column with a request that counts from 0. The two APIs can disagree by one position.

The Lens filter catalogue needs a free text item for this filter:

```json
{
  "fieldType": "string",
  "key": "genomic_position",
  "name": "Genomic position",
  "type": "EQUALS",
  "infoButtonText": ["chr:pos, chr:pos-end or chr:pos:ref:alt, with an optional build in front"]
}
```

### Counting

- Each patient counts once, in every total and in every stratifier value.
- A patient with two diagnoses appears in both diagnosis values, so the values can add up to more than the total.
- A patient without a value is not in that stratifier, unless a code lists `null`.
- With a path to a column of an ontology table, such as `code`, a term that has no code is left out of the stratifier, also when a code lists `null`.
- A stratifier in the patient block counts all values of the matching patients, not only the values that the query asked for.
- A patient matches a `specimen` filter when at least one of their samples does.
- A sample counts when it meets the query itself. A filter of the `specimen` block looks at that sample. A filter of the `patient` block looks at its patient.
- A query for serum leaves out the DNA samples of the same patient. A query for women counts all their samples.
- A sample of two patients counts once. It meets a patient filter when one of its patients does.
- A patient can match while no single sample meets all sample filters. The patient then counts, and no sample does.
- A stratifier in the `specimen` block counts samples.

### Roles and privacy

| Role | Numbers |
| ---- | ------- |
| Viewer and higher | exact |
| Count | exact |
| Aggregator, Range | tens, rounded up. Zero stays 0 |
| Exists, Member, or no role | refused with 403 |

The endpoint counts with [cubes](dev_graphql.md#cube-count-rows-per-group), so the rules of a cube apply. Each number is rounded when the user is below Count on one of the tables behind that number. A [custom role](use_permissions.md#custom-roles) with select on a table counts as Viewer for that table.

A user needs at least Range on the tables of the blocks, of the filters in the query, and of all stratifiers. That includes tables in other schemas on your paths. For ontology tables, any role in their schema is enough.

#### What a user below Viewer can use

A path can go through tables where the user is below Viewer. The value at its end needs one of these:

- It comes from a table where the user has Viewer. Every role can view the ontology tables of its schema. If the path ends at a link, and the key of the linked table holds links too, the user needs Viewer on those tables as well.
- It is a boolean or an enum.
- It is a group of numbers, dates, or periods that the schema declares with [`groupBreaks`](use_schema.md#groupbreaks). A filter from 40 to 49 years then works, and a filter from 42 to 45 years does not.

A query that needs more gets a 403 that names the column or the table. This holds for each filter in the query, and for each stratifier in the mapping. One stratifier that a user cannot see refuses the queries of that user, so leave it out if those users must search.

In the patient registry, a user below Viewer can use `gender`, `diagnosis`, `sample_kind`, and `age_at_diagnosis` with `groupSize: 10`. An age today, a date, and a genomic position need Viewer.

A filter on samples needs Viewer too when the refback of the patient table leads to a parent of the sample table, and the filter uses `null` or a column of that parent. The server then has to look at the kind of each row. In the patient registry this holds for a code that lists `null` on `storage conditions`. A refback that leads to the sample table itself avoids this.

#### Few patients

For a user below Count, a query that matches 10 patients or fewer returns the totals and no stratifier values, in both blocks. When more than 10 patients match but 10 samples or fewer, only the `specimen` stratifiers stay empty. The answer does not say that values were left out. An Aggregator who asks for women gets:

```json
{"stratifiers":{"gender":{},"diagnosis":{},"age_at_diagnosis":{},"sample_kind":{}},"totals":{"patient":10,"specimen":20}}
```

> **Warning:** this rule does not stop someone who compares the answers of several queries. That person can still learn about a few patients. Give roles below Count only to people you trust with this.

### Errors

An error has an HTTP status and a message:

```json
{"errors":[{"message":"unknown filter key 'shoe size'"}]}
```

A message repeats at most 100 characters of a value that you sent.

A count of 0 with status 200 is not an error. Check the spelling and capitals of the value, and remember that [child terms are not included](#paths).

| Status | Message | What to do |
| ------ | ------- | ---------- |
| 400 | `unknown filter key '...'` | Add the key to `filters`, or remove it from the query. |
| 400 | `Unsupported type '...' for filter key '...'` | Use a type from [Request types per key](#request-types-per-key). |
| 400 | `Unsupported operand '...'` | Use `AND` or `OR`. |
| 400 | `The value of filter key '...' must be a string or a list of strings` | Add `value`. Put numbers in quotes for `EQUALS`. |
| 400 | `Value '...' of filter key '...' is not a ...` | Send a value of the type of the column. |
| 400 | `A value of filter key '...' holds a NUL character` | Remove the character. |
| 400 | `The range of filter key '...' ...` | Send `min`, `max`, or both, as whole years or `YYYY-MM-DD`. |
| 400 | `... is not of the form chr:pos, ...` | Use a [position form](#genomic-positions). |
| 400 | `The body is not JSON`, or a message about `operand`, `key`, or `children` | Fix the query. |
| 400 | `Invalid token or token expired` | Create a new token. |
| 403 | `You need at least the Range role on schema ...` | Give the user a role, and check the token. A request without a token and a wrong schema name give this too. |
| 403 | `You need a role on schema ... to query this schema` | Give the user a role on that schema. |
| 403 | A message that a filter, `breaks`, or the query needs `VIEWER` or another role | See [What a user below Viewer can use](#what-a-user-below-viewer-can-use). |
| 403 | `Cross-site request rejected: origin does not match this server` | Call the endpoint from a server, not from a web page on another host. |
| 404 | `Schema ... has no setting lens_config` | Save the mapping. |
| 500 | `lens_config: ...` | Fix the mapping. See below. |
| 500 | `The database could not count.` | Ask your system administrator to look in the server log. |
| 500 | `The database could not count. The query took too long.` | Ask for less, or try again when the server is less busy. A database query stops after a time limit. After a large import, wait some minutes and try again. |

The mapping is checked at each request, so a mistake in it shows at your next query. These are the messages after `lens_config:`.

| Message | What to do |
| ------- | ---------- |
| `cannot be read ...` | Fix the YAML. The message names the line or the key. A misspelled key gives `cannot be read at '...'`, and so does an entry without `{ path: ... }`. |
| `exactly one block must have no 'patient' column` | Add the `patient` key to every block except the one that counts patients. |
| `block '...' names unknown table '...'` | Use the table name from the schema. |
| `column '...' does not point to table '...'` | Name a column of a [reference type](#mapping) that points to the patient table. |
| `key '...' has no path` | Add `path`. |
| `key '...', path '...': unknown column '...'` | Use the column name from the schema. |
| `cannot continue after column '...'` | Only a reference or ontology column can have a next step. |
| `does not end in a column with a single value` | See [Paths](#paths). |
| `more than one table has a column '...'` | Two subtables have a column with this name. Rename one. |
| `key '...': code '...' lists no term` | Write `[null]` for an empty column. |
| `key '...' is used twice` | Use each name once. |
| `a position cannot be a stratifier` | Move the key to `filters`. |
| `cannot count per value of this column` | Use a column that [a stratifier can count](#paths). |
| `a filter takes null only on a path of one column` | Remove `null`, or give the stratifier its own `values`. |
| `table '...' needs a refback to column '...' of table '...'` | Add a refback column to the patient table. |
| `the type position needs ...` | Give all six `columns`, and end the path in a reference to the variant table. |
| `column '...' of '...' is not ...` | Point to a column of the listed type. |
| `only the type position has 'columns'` | Remove `columns`, or add `type: position`. |
| `the type age needs a date column` | Remove `type`, or use a date column. |
| `groupSize needs a period column or the type age` | Remove `groupSize`, or add `type: age`. |
| `groupSize must be 1 or more` | Use 1 or more. |
| `unknown type '...'` | Use `age`, `position`, or no `type`. |
