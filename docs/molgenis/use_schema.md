# Schema definition

A MOLGENIS [database](use_database.md) is defined by its schema. The schema enables rich data modelling using tables, columns and relationships.

You can create complete custom database schemas using the molgenis schema editor or by uploading a 'EMX2' schema file format. First create a sheet in Excel
named `molgenis`. Or create a molgenis.csv or molgenis.tsv sheet and upload it as part of a zip file. Note: you can upload the data in the same file as well.
For that make sure each Excel sheet or .tsv/.csv file is named in your molgenis metadata sheet.

## Example of a 'molgenis' schema

| tableName | columName | type | key | required | description               |
|-----------|-----------|------|-----|----------|---------------------------|
| Person    |           |      |     |          | my person table           |
| Person    | id        | int  | 1   |          | id is part of primary key |
| Person    | firstName |      | 2   |          |                           |
| Person    | lastName  |      | 2   |          |                           |

Note: combination of Person.firstName + Person.lastName is unique in table Person.

## Simple columns

You can describe basic columns using:

### tableName

Will be the name of the table. Must be unique per database (including present ontologies).

It must start with a letter, followed by zero or more letters, numbers, spaces or underscores. A space immediately before or after an underscore is not allowed. The character limit is 31 (so it fits in Excel sheet names).

Regular expression requirement: `^(?!.* _|.*_ )[a-zA-Z][a-zA-Z0-9 _]{0,30}$`  
See the [database naming requirements](./use_database.md#naming-requirements) for some examples (keep in mind a database name allows for `-` as well).

Settings defined on a line with the `tableName` without a `columnname` will apply to the table instead of a column.

### columnName

Will be the name of the column. Must be unique per tableName. Default value: empty

It must start with a letter, followed by zero or more letters, numbers, spaces or underscores. A space immediately before or after an underscore is not allowed. The character limit is 63 (PostgreSQL limit for identifiers before they get truncated).

Regular expression requirement: `^(?!.* _|.*_ )[a-zA-Z][a-zA-Z0-9 _]{0,62}$`  
See the [database naming requirements](./use_database.md#naming-requirements) for some examples (keep in mind a database name allows for `-` as well and has a lower character limit).

If a `columnName` contains spaces, it is escaped to camelCase for usage as variable.
For example, `first name` would be defined as `firstName` when creating a validation expression.

### columnType

Will be the type of column. Ignored if columnName is empty. See section on columnTypes below. Default value: string. MOLGENIS supports the following types (type
names are case insensitive):

#### Basic types

- string : default when no type is provided
- bool
- int
- bigint
- decimal
- date
- datetime
- period : string as a ISO 8601 duration containing Years, Months and/or Days. (P2Y4M30D)
- uuid
- json : validates json format (must be an array or object!)
- file
- text : string that displays as text area

#### Special types

- auto_id: will be set to an automatically assigned value. Use in combination with key=1 for automatic primary key. Use in combination with 'computed' to add
  pre/postfix to your auto_id.
- email: string that displays as email link
- hyperlink: string that displays as url link

#### Relationships

- radio: foreign key (many-to-one)
    - values are shown as a radio group
    - cascadeDelete: if set to TRUE, when the foreign record is deleted, the record in this table will also be deleted. Default value: FALSE
- checkbox: multiple foreign key (many-to-many)
    - values are shown as a checkbox group
- select: foreign key (many-to-one)
    - values are shown in a dropdown menu as a radio group
    - cascadeDelete: if set to TRUE, when the foreign record is deleted, the record in this table will also be deleted. Default value: FALSE
- multiselect: multiple foreign key (many-to-many)
    - values are shown in a dropdown menu as a checkbox group
- refback: to describe link back to ref/ref_array (aka one_to_many/many_to_many)
    - values shown as an expandable card which displays the complete record when expanded. The foreign record can be edited or deleted if a user has permission to do so.
- ref (deprecated) : foreign key (aka many-to-one)
    - ontology: is a ref that is rendered as ontology tree (if refTable has 'parent'). In case of ontology, the refTable is automatically generated.
    - cascadeDelete: if set to TRUE, when the foreign record is deleted, the record in this table will also be deleted. Default value: FALSE
- ref_array (deprecated): multiple foreign key (aka many-to-many).
    - ontology_array: is ref_array that is rendered as ontology tree (if refTable has 'parent'). In case of ontology, the refTable is automatically generated.

In the forms, checkbox and radio types will display a limited number of foreign keys. Additional values can be shown by clicking the _show more_ button. A search field will be shown for larger reference datasets. For select and multiselect types, a limited number of foreign keys will be displayed by default (e.g., the first ten values) when the dropdown menu is expanded, and additional values will be shown upon scroll. Users can further customise the display of the dropdown menu by searching for values and sorting by columns in the foreign table, as well as filtering for selected values or removing all selected foreign keys.

NOTE: when using any of the above relationship types, the "refTable" must also be provided.

#### Arrays (i.e. list of values)

- string_array
- bool_array
- int_array
- bigint_array
- decimal_array
- date_array
- datetime_array
- period_array
- jsonb_array
- uuid_array
- text_array
- email_array
- hyperlink_array

#### Enumerations (fixed list of allowed values)

- enum : one value from a fixed list that you declare in the column's `allowedValues`
- enum_array : several values from that same list

An enumeration needs no ontology or reference table. The list belongs to the column. See [allowedValues](#allowedvalues).

#### Module selection (optional groups of columns)

- module : a row selects one module
- module_array : a row selects several modules

See [Modules](#modules).

#### Layout (static content, not an input)

- heading: will show the 'name' of your column as header, and optionally description below. Can be used to partition your forms/reports.
- section: same as 'heading' except that each section will be shown on separate page in the form. Particularly useful for very big forms. When used, columns of 
  type=heading will be treated as subheaders.

### allowedValues

The allowed values of an `enum` or `enum_array` column. Write them in one cell, separated by commas. MOLGENIS keeps them in the order you write them, in the forms, the filters and the API.

| tableName | columnName      | columnType | allowedValues  |
|-----------|-----------------|------------|----------------|
| Types     | enum type       | enum       | yes,no,unknown |
| Types     | enum array type | enum_array | red,green,blue |

In a CSV file, put the cell in double quotes: `"yes,no,unknown"`. A spreadsheet program does this for you. To use a comma inside one value, put that value in double quotes as well, and double every quote, as CSV requires: `"""small, medium"",large"` gives the two values `small, medium` and `large`. MOLGENIS removes spaces around each value.

MOLGENIS checks the list when you save the model. It rejects the model, names the column, and saves nothing if:

- an enum column has no allowed values
- a value is blank
- a value appears twice
- a column of another type has `allowedValues`

A list can lose values, as long as one value remains.

MOLGENIS checks every row you write, whether it comes from a form, a CSV upload, or the GraphQL and REST APIs. It also checks a value that comes from a [defaultValue](#defaultvalue) or a [computed](#computed) expression. It rejects a value outside the list and names the column and the value. The match is exact and case sensitive, but spaces around a value are ignored. An empty value passes. Use `required` to forbid it. For an `enum_array`, MOLGENIS checks each element.

MOLGENIS does not re-check existing rows when you change `allowedValues`. A row that holds a removed value fails on its next write, even when you change another field of that row. The form shows that field empty, and the filter cannot find the row by the removed value. So before you remove or rename a value, update the rows that hold it, for example with a CSV upload. A direct SQL write is not checked.

In the forms:

- an `enum` shows a radio group, whatever its length. You can clear an `enum` that is not required.
- an `enum_array` shows a checkbox group, whatever its length.

Write the `defaultValue` of an `enum_array` as a comma-separated list, for example `red,blue`. Put a value that holds a comma in double quotes: `"other, please explain",red`.

The table filters show enum columns by default.

For a long list, or a list that needs labels or a hierarchy, use an [ontology](#ontologies).

### key

Will indicate that a column is part of a key. Ignored if columnName is empty. Key means values in this column should be unique within the table. When key=1 this
is used as the primary key in the user interface, upload and API. Other key>1 can be used to create a secondary key. Default value: empty

### required

When required=TRUE then values in this column must be filled. When required=FALSE then this column can be left empty. Default value: FALSE.

Besides TRUE and FALSE, it is also possible to provide a JavaScript expression using conditional logic based on the values of other columns.

For instance, consider a table with 'name' and 'surname' fields. If the 'name' field is provided, the 'surname' field should also be populated. The expression for the surname field could look like:
`if(name!=null) 'Surname should be provided when name is not null'`

The string after the expression is the validation message returned when the expression yields `true`, and the field is not provided.

It's also possible to use an expression without an error message:
`name != null`.
Will return the expression as an error message.

Expressions can also reference multiple fields. For example, consider a 'pet' table with the following fields:

- `species` (string)
- `onMedication` (bool)
- `age` (int)
- `weight` (decimal)
- `medicalStatus` (string)

The following expression would make 'medicalStatus' required if a cat is old, heavy, and on medication:
`if(onMedication && age > 10 && weight > 3 && species === 'cat')
'Medical status should be provided when an old fat cat is on drugs'`

### defaultValue

Using 'defaultValue' you can set a default value for a column. In forms, this value will be pre-filled.
When uploading csv/excel all empty cells will receive the defaultValue (in insert and update)
Optionally you can also use javascript expressions. For example:

- `duck` would set a string value
- `1` would set a numeric value
- `=new Date().toISOString()` provides automatic date/dateTime
- `={name:"green"}` could be default value for an ontology\_
- `=[{name:"green"}]` could be default value for an ontology_array

Known limitation: doesn't work for columns refering to a table with composite primary key (i.e. having multiple key=1 fields).

### semantics

Using semantics allows for defining how a table should be represented in RDF.
For a detailed description on how to use this field, see [this section](./semantics.md).

### label,label:en,label:fr etc

Using label you can change the labels in forms. Typically useful for data capture and surveys. Using :suffix you can give labels for multiple languages, e.g.
label:fr is for the french language. The shorthand 'label' is synonymous to 'label:en'.

N.B. to enable localized labels you must change database setting 'locale' to value `["en","fr","de"]` from default
`["en"]` (use the locales you want to define in your models, we recommend to use the ISO language codes);

### description

Text value that describes the column, or when columnName is empty, the table.

### form label

Optional string value that defines a label to shown when the field is used within the context of a form.

### display

Optional. Says how a column shows when MOLGENIS displays a record. It does not change the
edit form. The value is case-insensitive. The sheet export writes it in lowercase.

A column takes one display value. The value is one of two kinds.

**The part of a row.** These values apply when the rows of a table appear in a list, for
example as cards on the page of another record.

| display       | the column shows as                    |
|---------------|----------------------------------------|
| `title`       | the title of the row                   |
| `subtitle`    | the line under the title               |
| `description` | the description of the row             |
| `logo`        | the logo or image of the row           |
| `detail`      | a field in the detail of the row       |
| `hidden`      | nothing, on the record page or in a list |

When more than one column has the display `title`, the first by position is the title. A row
whose `title` value is empty, or a row of a table with no `title` column, takes the reference
label of the list it is in, or else its key. A column of many values, such as a `ref_array`, is
not used as the title.

When any column of a table has one of these values other than `hidden`, a row of that table in
a list shows only those columns. A table that sets only `hidden` keeps the default columns, without
the hidden ones. A table that sets only `title` loses the default description and detail
columns, so set `description` and `detail` too.

**The layout of a nested list.** These values apply to a `ref`, `ref_array`, `refback`,
`select`, `radio`, `multiselect` or `checkbox` column. On the record page, the rows behind
the column show in that layout. With `table`, `cards` or `list` they show in a block of their
own, with the column label as its title. With `links` or `bullets` they show as the value of an
ordinary field, under the heading the column is in. An `ontology` column takes none of them.

| display   | layout                           |
|-----------|----------------------------------|
| `table`   | a table of the rows              |
| `cards`   | a card for each row              |
| `list`    | a list of the rows               |
| `links`   | a link for each row              |
| `bullets` | a bulleted list of the row names |

An unknown value, a layout value on a column that is not a reference, or `title` on a `file`
column is an error that names the table and the column.

## Cross-references

You can define cross-references from one table to another by using the types listed in the [relationship types](#relationships) section. In postgresql, these cross-references translate, and array of foreign key with triggers protecting foreign key constraints respectively. When using cross-references, the name of the reference table (_refTable_) is required.

### refTable

This metadata is used to define relationships between tables. When columnType is radio/checkbox/select/multiselect, then you must provide refTable. In simple cases, this is all you need. The value of refTable is the name of the table (a _tableName_). You can also reference a table in another schema. To do so, provide the name of the schema in _refSchema_. N.B. if your columnType is not one of these types, then having refTable will produce an error. Default value: empty

A simple reference:

| tableName | columName | type  | key | refTable | required | description               |
|-----------|-----------|-------|-----|----------|----------|---------------------------|
| Person    |           |       |     |          |          | my person table           |
| Person    | id        | int   | 1   |          |          | id is part of primary key |
| Person    | firstName |       | 2   |          | TRUE     |                           |
| Person    | lastName  |       | 2   |          | TRUE     |                           |
| Pet       | name      |       | 1   |          |          |                           |
| Pet       | species   |       |     |          | TRUE     |                           |
| Pet       | owner     | radio |     | Person   | TRUE     | foreign key to Person     |

Note: when key=1 then automatically required=TRUE

### refBack

If you want to create a two-directional relationship, you can use columnType=refback + refBack=aColumnName. The refBack should then refer to a column in refTable that is of columnType=ref or columnType=ref_array and refers to this table. A refback column behaves as a ref_array, but is in fact either many_to_many or many_to_one, depending on whether the refback is ref or ref_array. Refback columns are read-only (i.e. you cannot insert/update data in these columns). See
the example below.

### refLink

!> This functionality is currently not configurable through the web interface.

When dealing with a design where a composite key indirectly refers to the same table through multiple layers,
one can use `refLink` to simplify the data processing. This way, complex duplicate mentioning of the same "final table"
is unneeded and only the additional primary keys still need to be mentioned for the in-between tables.

For example, imagine `observations` about `samples` taken from `patients`:

```mermaid
---
config:
    markdownAutoWrap: false
---
flowchart LR
  observations["`**observations**
      patient: key=1 ref(patients)
      sample: key=1 ref(samples) refLink(patient)
    `"]

  samples["`**samples**
      patient: key=1 ref(patients)
      id: key=1 string
    `"]

  patients["`**patients**
      id: key=1 string
    `"]

  observations-->|sample|samples
  observations-->|patient|patients
  samples-->|patient|patients

  classDef default text-align:left;
```

Here, `observations` has a composite key that refers to both `samples` and `patients`. Because `samples` also has a composite key with a reference to `patients`, `observations` indirectly refers to `patients` twice (once via `patient`, once via `sample`'s key). Therefore, `sample` in `observations` can set a `refLink(patient)` to indicate that the `patient` part of `samples` is identical to the `patient` already on `observations`. This way, only `id` from `samples` needs to be specified during data processing. Note that `samples` requires a non-ref column (here `id`) for this to function properly.

For a data export, `samples` and `patients` stay identical no matter if a `refLink` is used. However, `observations` will be simplified by using a `refLink`, as explained in the table below:

| column  | without refLink  | with refLink | explanation                                                                  |
|---------|------------------|--------------|------------------------------------------------------------------------------|
| patient | patient          | patient      | stays identical                                                              |
| sample  | sample.patient   |              | refLink makes this unnecessary                                                |
| sample  | sample.id        | sample       | column name can be simplified as only 1 remaining column needs to be defined |

?> Want to try out a `refLink` example? Download it [here](https://github.com/molgenis/molgenis-emx2/raw/master/docs/resources/reflink_example1739203151994.zip) and upload it to a database without a schema. The downloadable example uses generic `table1`/`table2`/`table3` names but has the same structure as the schema above.

## Ontologies

Schema allows for some magic for columns of type 'ontology' and 'ontology_array'. For these columns, the referred table is automatically created, using refTable
as the name.

The ontology table minimaly needs the following content

| name  |
| ----- |
| term1 |
| term2 |

A more advanced example

| name    | parent | label | description                           | ontologyURI |
| ------- | ------ | ----- | ------------------------------------- | ----------- |
| term1   |        |       |                                       |             |
| term1.a | term1  |       |                                       |             |
| term1.b | term1  | b     | this will show 'b' instead of term1.b |             |

Explanation:

- parent - will show terms in a hierarchy
- label - Note that by default the 'label' will be same a name. However in user interface tree input it can be desirable to show another label.
- ontologyTermURI - hyperlink to persistent identifier
- order - use this to change the order, otherwise insertion order will be used

## Expressions

You can further fine tune the behavior of tables using molgenis expressions.

### Helper functions

Expressions can use a helper function `simplePostClient(query: string, variables: object, schemaId?: string)` to do a blocking GraphQL request. Providing a GraphQL query, variables and a optional schemaId the function will return the requested data in json format. Please use sparingly, this may slowdown interface reactivity.

Example usage of `simplePostClient` as a default value expression.

```js
=(function () {

  let result = simplePostClient(
    `query Visits_synostosis( $filter:Visits_synostosisFilter, $orderby:[Visits_synostosisorderby] ) { Visits_synostosis( filter:$filter, limit:20, offset:0, orderby:$orderby ) { suture {name, label} mg_insertedOn }}`,
    {
      filter: { belongsToSubject: { equals: [{ id: belongsToSubject.id }] } },
      orderby: { mg_insertedOn: "ASC" },
    }
  );

  return {
    name: result?.Visits_synostosis[0]?.suture?.name,
  };

})()
```

### computed

Enables you to compute a value. Computed values are computed before a record is inserted/updated. The computedColumn must contain valid javascript returning the value. All columns of the table are available as variable. Computed values are read-only in the user interface.

For example:

| tableName | columnName | key | computed                  |
| --------- | ---------- | --- | ------------------------- |
| parts     | id         | 1   | productNo + "\_" + partNo |
| parts     | productNo  | 2   |                           |
| parts     | partNo     | 2   |                           |

#### in combination with type=AUTO_ID

This will generate a value for a column by using the special `${mg_autoid}` token in the computed expression. For 
example:

| tableName | columnName | key | type    | computed             |
|-----------|------------|-----|---------|----------------------|
| parts     | id         | 1   | AUTO_ID | foo-${mg_autoid}-bar |

${mg_autoid} with prefix and postfix `foo-${mg_autoid}-bar` would result in something like `foo-QJdAS6LqfA-bar`

By default, the `${mg_autoid}` token is parsed to an encoded snowflake value. But it also accepts optional parameters to
customize the generated ID. When called in a function-like manner, e.g. `${mg_autoid()}`, the generated value is no
longer an encoded snowflake but a randomized value based on the token parameters:

- **format**: Character set to use (`letters`, `numbers`, or `mixed`)
    - `letters`: A-Z, a-z only
    - `numbers`: 0-9 only
    - `mixed`: Letters and numbers (default)
- **length**: Number of characters to generate (default: 12)

| computed expression                           | example output          |
|-----------------------------------------------|-------------------------|
| `${mg_autoid}`                                | `QJdAS6LqfA`            |
| `${mg_autoid()}`                              | `1hsZ5aK3wqUA`          |
| `${mg_autoid(length=8)}`                      | `xK1pQw9m`              |
| `${mg_autoid(format=letters)}`                | `aBxZmKpQwRtY`          |
| `${mg_autoid(format=numbers)}`                | `394857261039`          |
| `${mg_autoid(format=letters, length=6)}`      | `aBxZmK`                |
| `user-${mg_autoid(format=numbers, length=8)}` | `user-39485726`         |
| `${mg_autoid(format=mixed, length=16)}-prod`  | `aB3xZ9mK1pQw5tYu-prod` |

**Choosing an auto id Format**

When selecting an auto id format, consider the **expected number of rows** in your dataset.

- IDs are generated randomly to support data anonymization.
- If 50% of the ID pool is already in use, there is a 50% chance of generating a duplicate ID.
- The system automatically retries a limited number of times to find a unique ID.
- **Note**: Retries are not guaranteed to succeed if the ID pool is nearly exhausted.
  

?>**Best Practice**: Choose an id format with a sufficiently large pool to minimize collision risk. For example,
  if you expect around 10,000 records, choose a format that allows for at least 10,000,000 rows. The number of
  available rows can be calculated using the number of the chosen character set to the power of the length of the
  format (excluding prefix and suffix).

### validation expression, visible expression

Validation expressions and visible expressions are used to fine tune forms. Validation expressions must be valid javascript.

Validation expressions must return either null or true. Otherwise they will show an error message and prevent insert/update. In case of 'false' the visible
expression itself is shown. Otherwise, the return value of the expression will be shown. For example:

| validation                                                                 | message                                                                           |
| -------------------------------------------------------------------------- | --------------------------------------------------------------------------------- |
| `price > 1`                                                                | Application of validation rule failed: price > 1                                  |
| `if(price<=1)'price should be larger than 1'`                              | Application of validation rule failed: price should be larger than 1              |
| `/^([a-z]+)$/.test(name)`                                                  | Application of validation rule failed: /^([a-z]+)$/.test(name)                    |
| `if(!/^([a-z]+)$/.test(name))'name should contain only lowercase letters'` | Application of validation rule failed: name should contain only lowercase letters |

Special attention needs to be paid when validating if a field is empty or not (as filled in fields that get emptied are different from never filled in fields).
While [required](#required) should be used to ensure a field itself is filled, when creating expressions (that include other fields), use the following:

| validation               | functioning                       |
|--------------------------|-----------------------------------|
| `columnName?.length > 0` | Field 'columnName' must be filled |
| `!(columnName?.length)`  | Field 'columnName' must be empty  |

Visible expressions must return a value that is not false or undefined, otherwise the column stays hidden in the user interface. In the event that javascript
throws an exception, this is shown in user interface/error message. For example:

| visible                                   | description                                                      |
| ----------------------------------------- | ---------------------------------------------------------------- |
| `pets?.some(pet => pet.name === 'pooky')` | will only be shown when 'pooky' was selected in 'pets' ref_array |

## Table inheritance

You can reuse table definitions, and make more specialized tables using 'tableExtends'.

### tableExtends

Should contain the value of an existing tableName. When providing tableExtends, the column with 'columnName' should be empty. It means the columns defined in
that tableName will be added to this table. In addition, rows added to this table, will also be visible in the table that is extended.

To extend several tables, list their names separated by commas. In a CSV file, put quotes around the list. The table gets the columns of every parent, and its
rows are visible in every parent.

All parents must share one root table. In this example the root table is Animal: Swimmer and Runner extend Animal, and Amphibian extends both. The four tables
are connected like a diamond, so this is also called 'diamond inheritance'.

| tableName | tableExtends   | columnName | key |
| --------- | -------------- | ---------- | --- |
| Animal    |                |            |     |
| Animal    |                | name       | 1   |
| Swimmer   | Animal         |            |     |
| Swimmer   |                | depth      |     |
| Runner    | Animal         |            |     |
| Runner    |                | speed      |     |
| Amphibian | Swimmer,Runner |            |     |

- Two parents cannot define a column with the same name.
- A 'refSchema' applies to every parent in the list.
- You cannot drop a table that extends another table while it has rows. Delete these rows first, or drop the root table and all tables that extend it in one change.
- You can later add a parent to a table that already extends a table. Each row of the table gets a row in the new parent. A required column of the new parent gets its `defaultValue` in these rows. Without a `defaultValue` it stays empty until you fill it in, and you must fill it in the next time you save the row.
- You cannot remove or replace a parent, add a parent to a root table or a module, or add a parent that has another root table.

### Modules

A module is a group of columns that only some rows need. Each row selects its modules in a column of type `module` or `module_array`. In this example, each subject
answers the questions of its own diagnoses.

| tableName         | tableExtends | tableType | columnName | columnType   | key | allowedValues     |
|-------------------|--------------|-----------|------------|--------------|-----|-------------------|
| Subject           |              |           |            |              |     |                   |
| Subject           |              |           | subjectId  | string       | 1   |                   |
| Subject           |              |           | diagnoses  | module_array |     | Cockayne,Advanced |
| Cockayne          | Subject      | MODULE    |            |              |     |                   |
| Cockayne          |              |           | weight     | decimal      |     |                   |
| Advanced          | Cockayne     | MODULE    |            |              |     |                   |
| Advanced          |              |           | score      | int          |     |                   |

A subject that selects `Cockayne` has a `weight`. A subject that selects `Advanced` has a `score` and a `weight`. You read and write these columns through `Subject`.
MOLGENIS ignores a value for a module that the row does not select.

If a row switches a module off, MOLGENIS deletes the data of that module for that row.

In a form of the new app, select the modules of the row. Each selected module then shows its columns in a section of its own, below the columns of the table.

The rules for a model are:

- A module has tableType `MODULE`. It extends exactly one table in the same schema. That table is a root table or another module of the same root table. A module is not
  a subclass.
- You add a `module` or `module_array` column to a root table only. Its `allowedValues` are names of modules. Without `allowedValues` the row can select every module of
  the table.
- A row that selects a module also selects the module that it extends.
- You cannot rename a module.
- You cannot drop a module while `allowedValues` names it or a row selects it.
- A `module` or `module_array` column keeps its type. No other column can become one. You cannot drop it while a row selects a module in it.
- You can remove a name from `allowedValues`. Rows that selected the module keep their data.
- You write a module through its root table or a subclass. MOLGENIS refuses a direct write to the module table.
- A column name is unique across a root table, its subclasses and its modules.
- You cannot filter, sort or search on module columns yet.

A download has no file for a module. The file of the root table and of each subclass holds the module columns. Put the module columns in these files when you upload.

## molgenis_ontologies

## Cross schema references/extends

Usually it is good practice to keep all tables you work with in one schema, so you can upload/download them as a unit. However, there might be cases where you
want to refer to data in other schemas. For example, large reference sets, or a situation in which you have multiple organizations contributing data. For these
cases you can use 'refSchema'.

### refSchema

Using meta data 'refSchema' you can indicate that a refTable or tableExtends should look into other schema. In addition, binding to a particular schema greatly
limits flexibility of the data structure. An additional requirement is that the table from the other schema should not have a name conflict with any table in
the current schema. This is because in practice, the table from the other schema will be imported into the current schema.

### refLabel

Using 'refLabel' you can change the way on how a reference is being shown on the screen. By default the key=1 fields of the refTable are used. Caveat: you
should make sure that the refLabel is unique and not null and only uses fields that are part of a key. To make sure, we recommend you make the fields required 
and part of a secondary key, or that you use 'computed' to produce you ref_label as a key=x field.

Example:

| tableName | columnName | type | key | required | refTable | refLabel                 |
| --------- | ---------- | ---- | --- |----------|----------|--------------------------|
| person    | id         |      | 1   | true     |          |                          |
| person    | firstName  |      | 2   | true     |          |                          |
| person    | lastName   |      | 2   | true     |          |                          |
| person    | mother     | ref  |     |          | Person   | ${firstName} ${lastName} |

## Simple migrations

An advanced use case is if you want to use the molgenis.csv upload for simple migrations such as to rename or drop tables and/or columns in batch.
This functionality is also available in GraphQL (and is used by the schema editor app)

To use migrations you can annotate your molgenis.csv with

- oldName - will be used to rename columns or tables
- drop - will mark tables or columns to be deleted.

For example

| tableName | columnName | oldName  | drop |
| --------- | ---------- | -------- | ---- |
| newTable  |            | oldTable |      |
| newName   | columnB    | columnA  |      |
| newName   | columnC    |          | true |
| tableC    |            |          | true |

Will respectively

- rename oldName to newName
- rename columnA to columnB (even if it was in table oldTable)
- drop columnC
- drop TableC

## Changelog

You can track user-made data changes by enabling the changelog. When it’s turned on, the system logs all user edits in a dedicated changelog table. The changelog applies to the entire schema and can only be enabled or disabled at the schema level.

Admins and Managers can view the changelog by visiting: [server]/[schema]/settings/#/changelog (Open the Settings app and click the Changelog tab.)

To enable the changelog after creating a schema, add a setting with the key ```isChangelogEnabled``` and set it to ```true```. To disable it, change the value to ```false``` or remove the setting.
