# YAML model reference

Every key and rule of the YAML model format. For an introduction with examples, see
[Define a data model in YAML](yaml_model_format.md).

!> This page describes a proposed format. No MOLGENIS release reads it yet.

## Files

- A model is a root file. Its `tables:` holds the tables, inline as maps or as paths of table files.
- A table file holds one table, with the table keys below.
- A translation file holds the texts of one language. See [Translation files](#translation-files).
- Paths resolve relative to the file that names them.
- Any model file can be applied on its own, and any model file can be imported by another.
- The model API reads and writes the one-file form only, with every table inline. The templates
  loader reads files.

## Root keys

| Key | Value |
|---|---|
| `formatVersion` | The version of the format. The parser refuses a model newer than it supports. |
| `version` | The version of the model, in full semver: `1.2.0`, `1.3.0-rc.1`. |
| `description` | Text about the model. |
| `id` | The identity of the model: an absolute http or https URL. Required for a template in `templates/`. |
| `prefix` | A short name for the model. A letter, then letters, digits, `_` or `-`. |
| `basedOn` | The model this one derives from, as `<id>\|<version>`. Apply stores it and does not check it. |
| `requires` | The MOLGENIS versions the model needs, as a semver range: `{emx2: ">=12.0.0"}`. |
| `partial` | `true` allows references that do not resolve inside the model. |
| `tables` | The tables. A string is the path of a table file. A map is a table. |
| `imports` | Model files whose tables the inline tables of this file can select from. |
| `sources` | Prefixes for imports from another repo, each pinned to a release tag: `{shared: https://github.com/example/models@v2.0.0/}`. |
| `namespaces` | Prefixes for `semantics:`, as `prefix: IRI`. They add to or override the [built-in namespaces](semantics.md#defined-namespaces). |
| `additionalSchemas` | Companion schemas, keyed by their fixed name. A string is the path of a model file. A map is a model. |
| `permissions` | Default grants for roles, as `Role: user`. Role names as the UI shows them: `Exists`, `Range`, `Aggregator`, `Count`, `Viewer`, `Editor`, `Manager`, `Owner`. |
| `settings` | Schema settings, as `key: value`. |
| `data` | Folders of CSV files with reference data, one file per table. Loaded each time a schema is created from the model. |
| `demo` | Folders of CSV files with sample rows. Loaded when demo data is requested. |
| `navigation` | How the start page groups the tables. See [Navigation](#navigation). |
| `translations` | Translation files by language code: `{nl: translations/nl.yaml}`. The keys are the languages the model supports. |

The model API ignores `data:` and `demo:`, and returns a warning.

## Table keys

| Key | Value |
|---|---|
| `name` | The name of the table. Unique in the schema. |
| `label` | The display name. |
| `description` | Text about the table. |
| `semantics` | The RDF classes of the table, as IRIs or prefixed names. |
| `extends` | For a subtype: the subtypes it extends, as one name or a set. The root if absent. |
| `tableType` | `data` or `ontology`. `data` if absent. |
| `abstract` | `true` if no record can start from this table or subtype. |
| `unique` | The unique constraints. An entry is a column name, or a list of names for a constraint over several columns. The first entry is the primary key. |
| `indexes` | Database indexes, with the same entries as `unique`. Column order is index order. |
| `subtypes` | The subtypes of this table. Maps define them. Names take them from an import. |
| `columns` | The columns and headings, in form order. Maps define them. Names take them from an import. |
| `imports` | Model files this table takes from. |
| `settings` | Table settings, as `key: value`. |
| `aliases` | Other names for the table in a data file. |
| `token` | The key of this table in translation files, if not its name. |
| `oldName` | A former name. Apply renames the table from it, if a table with that name exists. |
| `drop` | `true` deletes the table and its data on apply. |

An entry of `subtypes:` takes `name`, `label`, `description`, `semantics`, `extends`, `abstract`,
`settings`, `aliases`, `token`, `oldName` and `drop`.

## Column keys

| Key | Value |
|---|---|
| `name` | The name of the column. Unique in the table. |
| `type` | The column type. `string` if absent. The types of [columnType](use_schema.md#columntype), lowercase, plus `subtype`, `subtype_array` and `parts`. |
| `required` | `true`, or an expression that says when a value is required. |
| `readonly` | The reason the column cannot be edited, as text. |
| `refTable` | The table a reference points to. `Schema.Table` for a table in another schema. |
| `refLink` | The column on this table that already holds part of the referenced key. See [refLink](use_schema.md#reflink). |
| `refLabel` | How a reference shows: `${firstName} ${lastName}`. |
| `refBack` | For a `refback` or `parts` column: the reference column on `refTable` that points back here. |
| `defaultValue` | The value of a new row, or an expression that gives it. |
| `validation` | An expression that a row must pass. |
| `visible` | An expression that says whether the column applies to a row. |
| `computed` | An expression whose result the server stores. |
| `semantics` | The RDF predicates of the column, as IRIs or prefixed names. |
| `formLabel` | The label in a form, if it differs from `label`. |
| `label` | The display name. |
| `description` | Text about the column. |
| `values` | For `enum` and `enum_array`: the allowed values. For `subtype` and `subtype_array`: the subtypes. |
| `subtype` | The subtype the column belongs to. The table itself if absent. |
| `cascadeDelete` | `true` deletes this row when the row it references is deleted. |
| `display` | How a record page shows the column: `title`, `subtitle`, `description`, `logo`, `detail`, `hidden`, or the layout `table`, `cards`, `list`, `links` or `bullets`. |
| `input` | The form control, such as `select`. |
| `aliases` | Other names for the column in a data file. |
| `ontologyTags` | For an `ontology` or `ontology_array` column: only terms whose `tags` hold one of these are allowed. |
| `token` | The key of this column in translation files, if not its name. |
| `oldName` | A former name. Apply renames the column from it, if a column with that name exists. |
| `drop` | `true` deletes the column and its data on apply. |

The reference types are `ref` and `ref_array`, plus `select`, `radio`, `multiselect` and
`checkbox`, which are `ref` or `ref_array` with another form control. A later version sets the
control with `input:`, and keeps `ref` and `ref_array` as the only reference types.

## Heading entries

| Key | Value |
|---|---|
| `section`, `heading` | The name. `section` starts a page of the form, `heading` a group in the current section. |
| `label` | The display name. |
| `description` | Text below the heading. |
| `visible` | An expression that says whether the columns under the heading apply to a row. |
| `token` | The key of this heading in translation files, if not its name. |

A heading groups the columns after it, up to the next heading or section. Its `visible` applies to
each of those columns.

## Expressions

`required`, `validation`, `visible`, `computed` and `defaultValue` take JavaScript expressions.

- An expression names a column by its identifier: the name in camel case, such as `yearOfBirth` for
  `year of birth`.
- `validation` passes on `true` or `null`. Any other value fails the row. A string is the error
  message.
- Apply refuses an expression that does not parse, or that names a column the table does not have.

## Taking from an import

These rules apply when a table has the name of a table in an imported model.

- With no `columns:`, the table takes every imported column, in the imported order. With no
  `subtypes:`, it takes every imported subtype.
- A list takes only what it names, in the order of the list.
- A `'*'` entry stands for every imported entry the list does not name, at that spot.
- A name takes the imported definition as it is.
- A qualified name, `Table.column`, takes a column of another imported table. It works in any
  table, also in one the model defines itself.
- A taken heading is one entry. A column under it is taken only when named, or covered by `'*'`.
- A table includes no column it does not take. A table whose `unique` names a column it does not
  take is an error.
- The taken table keeps the imported `label`, `description`, `semantics`, `settings`, `abstract` and
  `unique`. It may declare its own `unique:`.
- A taken column marked `subtype: X` is an error when the table does not take `X`.
- A taken subtype whose parent the table does not take is an error.
- A map in `columns:` defines a column of this table. Its name may not match a taken name. It may
  match an imported column that the table does not take.
- A name that does not resolve is an error.
- `imports:` applies to the file that declares it. The imports of a root file reach its inline
  tables, never its table files.
- An import is a relative path, or a `sources:` prefix and a path. A prefix pins a release tag, never
  a branch or a commit.
- A `sources:` value is a repository URL, `@`, a release tag and `/`.
- A relative path is in the repository and release of the file that names it. A prefixed path is in
  the repository and release of its prefix.
- A prefix that `sources:` does not declare is an error.

## Subtypes

- A subtype extends the table's root, or one or more other subtypes of the same root. Parents with
  different roots are an error. The order of `extends:` has no effect.
- A row holds a set of subtypes. A record started from a subtype also has every subtype it extends.
- A `subtype_array` column allows any combination of its `values`. A `subtype` column allows one.
- An `ontology` or `ontology_array` column is a pick column when its terms name subtypes. A term
  switches on the subtype whose name is the term's name or one of the term's `tags`. The column
  offers only such terms.
- A table may have several pick columns of either kind. A pick column marked `subtype: X` picks
  among the subtypes that extend `X`.
- A subtype needs no columns.
- A subtype in no pick column combines freely.
- Removing a subtype from a row deletes the values of its columns.
- No record can start from a subtype, or a root, with `abstract: true`.
- Each subtype is a table. Other tables can refer to it in `refTable`.

## Ontology tables

- An `ontology` or `ontology_array` column creates its `refTable` on apply, if the table does not
  exist.
- Export writes an ontology table as a stub: its name, `tableType: ontology`, label, description
  and semantics. Never its terms.
- Apply keeps the label and semantics of a stub.
- An `ontology` column that refers to a table that is not an ontology table is an error.
- `ontologyTags:` on an ontology column allows only terms whose `tags` hold one of the listed tags.

## Companion schemas

- The key under `additionalSchemas:` is the name of the schema. Its value is a model, inline as a
  map or as the path of a model file.
- Apply creates a companion that does not exist, and never changes one that does.
- References between companions must not form a cycle.
- `permissions:` on a companion sets its default grants when apply creates it.

## Translation files

A translation file maps names to texts in one language. It is flat, and repeats no model structure.

```yaml
Resources:
  label: Bronnen
end year:
  label: Eindjaar
  description: Het jaar waarin de verzameling van gegevens stopte.
Netherlands:
  label: Nederland
```

- A key is the name of a table, a subtype, a column, a heading, an ontology table, an ontology term
  or a navigation group, or a `token` that an element sets.
- An entry takes `label` and `description`.
- One entry translates every element with that name.
- An element with `token:` is translated by its token, not by its name.
- A model ships the translations of what it defines. An import brings its translations along.
- A name missing from a file falls back to the text in the model.

## Navigation

| Key | Value |
|---|---|
| `label` | The name of the group. |
| `description` | Text about the group. |
| `tables` | The tables and subtypes in the group, in order. Each has a `name` and an optional `description`. |

A table that no group names is not in the navigation, and still opens by URL. Without
`navigation:`, the navigation shows every table. A subtype is in the navigation only when a group
names it.

## Part-of

- A `parts` column on a parent table names, in `refBack:`, the reference on the child table that
  points back.
- That reference is required and part of the child's primary key.
- A child table is the target of one `parts` column at most.
- The child rows show inside the parent row, and have nested URLs.

## Aliases

- `aliases:` on a table or column lists other names a data file may use for it, such as a CSV header
  or a sheet name.
- Aliases act when data loads, never when a model applies.
- When an alias equals the name of another table or column, the real name wins.

## Apply

- Apply adds the tables and columns the model names.
- Apply updates each attribute that differs, including position, labels and table attributes.
- A table or column the model leaves out stays as it is.
- `oldName: x` renames `x` to the entry's name, if `x` exists. Otherwise it does nothing.
- `drop: true` deletes the table or column and its data.
- Apply deletes or renames nothing else.
- Applying the same model twice gives an empty plan the second time.
- The whole model, companions included, applies in one transaction.
- A dry run returns the plan and changes nothing.

## Export

- Export gives one file, with every table inline, in position order, and no imports.
- Export does not include companion schemas.
- Applying the export to the same schema gives an empty plan.
- Export never writes `oldName` or `drop`.
- Export leaves out defaults: `type: string`, an unset `required`, `tableType: data`, and an
  `extends:` that the root implies.

## Version and lineage

- A `formatVersion` newer than the parser supports is refused.
- `version` and the version in `basedOn` are compared by semver rules.
- Apply refuses a `version` lower than the stored one. There is no force option.
- `basedOn` records lineage only. Apply stores it, and export writes it. A re-apply without `id`
  keeps the stored value.
- Apply checks `requires` before it changes anything. The check ignores a pre-release tag on the
  engine version. `?ignoreRequires=true` skips the check on a pre-release engine only.

## Spelling

- `tables:`, `columns:`, `subtypes:` and `navigation:` are block lists, one entry per line.
- `values:`, `extends:`, `semantics:` and `imports:` are flow lists: `[a, b]`.
- `unique:` and `indexes:` are block lists. An entry is a name or a flow list of names.
- A column can be in more than one `unique` entry, and in more than one `indexes` entry.
- `extends:` is one name or a set. Export writes a set in alphabetical order.
- A reference to another schema is `Schema.Table`.
- A boolean is `key: true`.
- Type names and `display` values are lowercase.
- Translated text is in translation files, never in the model file.

## Errors

An error names the file and the YAML path, and the line where the parser knows it.

- An unknown key is an error.
- A key that occurs twice in one map is an error. The error names both lines.
- `profiles:`, `previousNames`, `key:` on a column, `keys:`, `subclasses:`, `modules:`,
  `landing:` and `label@nl` are unknown keys.

The JSON Schema of the format is generated from the validator's rules.

## Reserved keys

These keys are refused as unknown until a later version gives them a meaning.

| Key | Where |
|---|---|
| `columnOrder` | table |
| `migrations` | root |
| `since` | table, column |
| `apps`, `scripts`, `services` | root |

## Not in the format

- Custom roles and row-level security.
- Profile tags. CSV keeps its `profiles` column.
- `pattern`, `minimum_value` and `maximum_value`.
