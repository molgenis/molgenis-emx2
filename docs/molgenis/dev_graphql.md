# GraphQL in MOLGENIS

Each database in MOLGENIS has its own GraphQL endpoint that exposes a GraphQL API for the data model of that database.
In addition, at the root there is an instance-wide (root) API that operates across all databases.

For example:

- https://emx2.dev.molgenis.org/api/graphql - root (instance-wide) API
- https://emx2.dev.molgenis.org/pet%20store/api/graphql - API for database 'pet store'

Full documentation can be found while visiting the graphql-playground app. You can click 'docs' there.

- https://emx2.dev.molgenis.org/apps/graphql-playground/ - playground for the root API
- https://emx2.dev.molgenis.org/pet%20store/graphql-playground/ - example for database 'pet store'

> **Terminology:** a **database** is a single dataset with its own data model and GraphQL endpoint.
> Note that in the GraphQL API itself the fields are named `schema` / `_schema` / `schemas` (the
> internal name for a database). The **root** (instance-wide) API operates across all databases
> rather than on a single one.

## Table of contents

- [Functions available on all APIs](#functions-available-on-all-apis)
  - [Sign in](#sign-in) 
  - [Sign up](#sign-up) 
  - [Sign out](#sign-out) 
  - [changePassword](#changepassword) 
  - [createToken](#createtoken) 
  - [session object](#session-object) 
  - [settings](#settings)
- [Functions available per database](#functions-available-per-database)
  - [query schema](#query-schema)
  - [change schema elements](#change-schema-elements)
  - [drop/remove schema elements](#dropremove-schema-elements)
  - [Table-level permissions API](#table-level-permissions-api)
- [Table query and mutation functions](#table-query-and-mutation-functions)
  - [grouped counts](#grouped-counts)
  - [transactions](#transactions)
- [Implementation hints](#implementation-hints)
- [GraphQL endpoints for apps](#graphql-endpoints-for-apps)
- [GraphQL JavaScript Library (Query EMX2)](#graphql-javascript-library-query-emx2)

## Functions available on all APIs.

These functionalities are available for both the root (instance-wide) API and the per-database API.

### Sign in

Sign in to an existing account. 
When running in a website then a session will be created. 
However, when you use a script you can retrieve a token to authenticate in other calls. 
Provide these in subsequent request headers as `x-molgenis-token`, or as `Authorization: Bearer <token>`.

```graphql
mutation {
  signin(password: "bofke", email: "bofke@some.org") {
    message
    token
  }
}
```

### Sign up

```graphql
mutation {
  signup(email: "bofke@some.org", password: "somepass") {
    message
  }
}
```

### Sign out

```graphql
mutation {
  signout {
    message
  }
}
```

### changePassword

Change the password of the signed-in user. The current password must be provided as `oldPassword`.

```graphql
mutation {
  changePassword(oldPassword: "current password", password: "new password") {
    status
    message
  }
}
```

Admins can reset the password of another user without providing the old password:

```graphql
mutation {
  changePassword(email: "user@example.com", password: "new password") {
    status
    message
  }
}
```

### createToken

Create a token

```graphql
mutation {
  createToken(email: "admin", tokenName: "mytoken") {
    token
    message
  }
}
```

Tokens are stored as user settings (under the key `access-tokens`). To list them, query the current
user's settings with `_session { settings }`, or all users' settings with `_admin { users { settings } }`
— see [settings](#settings) for both queries.

### session object

In the session object you can get active account ('email'), the roles of this user, and a listing of the schema's in the
system.

```graphql
{
  _session {
    email
    admin
    roles
    schemas
  }
}
```

The `roles` field returns the names of the roles assigned to the current user as a plain list of strings (e.g.
`["Viewer", "Editor"]`). Use this for schema-level role checks such as `Manager` or `Editor`.

To retrieve computed per-table permissions for the current user, use `tablePermissions`:

```graphql
{
  _session {
    email
    admin
    roles
    tablePermissions {
      name
      canView
      canInsert
      canUpdate
      canDelete
    }
    schemas
  }
}
```

- `roles` — list of role name strings for the current user. Use for schema-level checks (e.g. `roles.includes("Manager")`).
- `tablePermissions` — effective permissions per table, computed from all inherited roles. Each entry contains:
  - `name` — table name
  - `canView` — user can read rows from this table
  - `canInsert` — user can insert rows into this table
  - `canUpdate` — user can update rows in this table
  - `canDelete` — user can delete rows from this table

### settings

MOLGENIS has a generic key/value settings query for storing settings on database level

```graphql
{
  _settings {
    key
    value
  }
}
```

On level of schema, tables you can follow similar queries

```graphql
{
  _schema {
    settings {
      key
      value
    }
    tables {
      settings {
        key
        value
      }
    }
  }
}
```

For current user you can query settings following same pattern

```graphql
{
  _session {
    settings {
      key
      value
    }
  }
}
```

To get settings for all users

```graphql
{
  _admin {
    users {
      email
      settings {
        key
        value
      }
    }
  }
}
```

To change settings you can use the 'change' mutation, e.g.

Database or schema settings (depending on database vs schema API):

```graphql
mutation {
  change(settings: [{ key: "key", value: "value" }]) {
    message
  }
}
```

Table settings:

```graphql
mutation {
  change(
    tables: [{ name: "mytable", settings: [{ key: "key", value: "value" }] }]
  ) {
    message
  }
}
```

> **Permissions:** these mutations are subject to authorization — e.g. changing table settings
> requires update permission on that table, schema settings require the Manager role. See
> [Permissions](use_permissions.md) for the full model.

User settings (only as admin, or settings of current user):

```graphql
mutation {
  change(
    users: [{ email: "bofke", settings: [{ key: "key", value: "value" }] }]
  ) {
    message
  }
}
```

## Functions available per database

### query schema

```graphql
{
  _schema {
    name
    tables {
      name
      id
      schemaId
      inherit
      tableType
      description
      columns {
        name
        id
        description
        position
        columnType
        key
        required
        refTable
        refLink
        refBack
        refLabel
        validation
        visible
        semantics
      }
      settings {
        key
        value
        table
      }
      semantics
    }
    members {
      email
      role
    }
    roles {
      name
    }
  }
}
```

> **Note:**  
> The `members` field is only accessible to users with sufficient permissions (e.g. admin users or users with an 
> **Owner** or **Manager** role). If you do not have the required permissions, this field will not be included in the 
> schema.

### change schema elements

You can change objects from schema query above and then pass them into the change function.

```graphql
mutation{
    change(
        tables: [...],
        members: [...]
        settings: [...]
        columns: [...]
    ){
        message
    }
}
```

### drop/remove schema elements

Note that settings can be on level of schema, or level of tables. In that later case you need to provide the table as
well.

```graphql
mutation {
  drop(
    tables: ["table1", "table2"]
    members: ["email1", "email2"]
    memberRoles: [{ email: "email3", role: "role1" }]
    settings: [{ key: "key1" }, { key: "key2", table: "table1" }]
    columns: [{ table: "table1", column: "column1" }]
  ) {
    message
  }
}
```

### Table-level permissions API

Custom roles with per-table grants can be managed through GraphQL. This is distinct from the standard
schema-wide roles (Viewer, Editor, Manager, etc.) — it allows a role to have access to only specific
tables, with independent SELECT / INSERT / UPDATE / DELETE control.

#### Query roles and their permissions

The `roles` field in `_schema` returns all roles — both system roles and custom roles — with their
effective permissions.

```graphql
{
  _schema {
    roles {
      name
      system
      permissions {
        table
        select
        insert
        update
        delete
        isRowLevel
      }
    }
  }
}
```

- `system: true` — built-in role (Viewer, Editor, Manager, …). Its permissions apply to all tables (`table: "*"`).
- `system: false` — custom role. Each entry in `permissions` targets a specific table.
- `select` — `true` when SELECT is granted, `null` when not.
- `insert` / `update` / `delete` — `true` when granted, `null` when not.
- `isRowLevel` — `true` when row-level security is active for this role on that table, `null` when not.

#### Query custom roles across all schemas (admin only)

On the root API (`/api/graphql`), admins can list the custom roles of every schema in one query
through `_admin { customRoles }`. System roles are left out. Each entry is one role in one schema,
with its permissions and the users assigned to it.

```graphql
{
  _admin {
    customRoles {
      schemaId
      role
      permissions {
        table
        select
        insert
        update
        delete
        isRowLevel
      }
      users
    }
  }
}
```

- `schemaId` — the schema the role belongs to.
- `role` — the name of the custom role.
- `permissions` — same fields as in `_schema { roles { permissions } }` above.
- `users` — the users who hold this role.

#### Create a custom role and grant permissions

Pass `roles` inside a `change` mutation. The role is created if it does not exist yet, then the
listed permissions are applied per field:

| Field value | Effect |
|---|---|
| `true` | Grant the privilege |
| `false` | Revoke the privilege |
| `null` / omitted | Leave the existing grant unchanged |

```graphql
mutation {
  change(
    roles: [
      {
        name: "TableAViewer"
        permissions: [
          { table: "TableA", select: true }
        ]
      }
    ]
  ) {
    message
  }
}
```

Grant write access to a second table on an existing role:

```graphql
mutation {
  change(
    roles: [
      {
        name: "TableAViewer"
        permissions: [
          { table: "TableB", select: true, insert: true, update: true, delete: true }
        ]
      }
    ]
  ) {
    message
  }
}
```

#### Revoke individual privileges

Pass `false` for any privilege you want to remove. Other privileges on the same table are not affected.

```graphql
mutation {
  change(
    roles: [
      {
        name: "TableAViewer"
        permissions: [
          { table: "TableA", select: false, insert: true }
        ]
      }
    ]
  ) {
    message
  }
}
```

This example revokes SELECT and grants INSERT on `TableA`. UPDATE and DELETE are left unchanged.

### Row-level security (RLS)

When `isRowLevel: true` is set on a permission, each row is then only visible to the role whose name is stored in the row's `mg_roles` column.

**How it works:**

- A `mg_roles` column (type `string[]`) is added to the table the first time any role is granted
  `isRowLevel: true`.
- A PostgreSQL policy is created that filters rows for SELECT, UPDATE, and DELETE:
  - Rows where `mg_roles` is `null` (empty) are **not** visible to users who only hold an RLS role.
    They are visible only to users with a schema-level role (Viewer, Editor, Manager, or Owner).
  - Rows where `mg_roles` contains a role name are visible only to users who hold that role
    (or to schema-level Viewer/Editor/Manager/Owner via bypass).
  - Users with a schema-level **Viewer** role (or higher: Editor, Manager, Owner) bypass the filter
    and always see all rows, including those with an empty `mg_roles`.
  - A user can hold both an RLS role and the schema **Viewer** role simultaneously. In that case the
    Viewer bypass applies to reads, so they see every row (including those with an empty `mg_roles`);
    their writes are still restricted to rows tagged with their RLS role.

> **Current limitation:** `mg_roles` is a `string[]` column, but only **one role per row** is
> currently supported. Do not set multiple values in the array — the behaviour is undefined.

**Enable RLS for a role:**

```graphql
mutation {
  change(
    roles: [
      {
        name: "TeamA"
        permissions: [
          { table: "Articles", select: true, insert: true, update: true, delete: true, isRowLevel: true }
        ]
      }
    ]
  ) {
    message
  }
}
```

**Insert a row restricted to a specific role:**

Set the `mg_roles` field to an array containing exactly one role name when inserting rows.

```graphql
mutation {
  Articles(
    insert: [
      { id: "a1", title: "Team A only", mg_roles: ["TeamA"] }
    ]
  ) {
    message
  }
}
```

A row tagged with `mg_roles: ["TeamA"]` is visible only to members of `TeamA` (and to users with
a schema-level Viewer role or higher). A row with no `mg_roles` value is **not** visible to users
who only hold an RLS role — it is visible exclusively to users with a schema-level role (Viewer,
Editor, Manager, or Owner).

**Disabling RLS:**

RLS is automatically disabled on a table when the last role with `isRowLevel` access is revoked. The
`mg_roles` column and its data are retained; only the filtering policy is removed.

### Remove a user from a role

`members` in a `drop` mutation removes a user from every role they hold in the schema. To take a
user out of one role only, pass `memberRoles` with the email and the role. Their other roles in the
schema stay as they are.

```graphql
mutation {
  drop(
    memberRoles: [
      { email: "user1@example.com", role: "TableAViewer" }
      { email: "user2@example.com", role: "TeamA" }
    ]
  ) {
    message
  }
}
```

Both `email` and `role` are required for each entry; the call fails if either is missing. This
works for custom roles as well as system roles (Viewer, Editor, Manager, …).

### Delete a custom role

```graphql
mutation {
  drop(
    roles: ["TableAViewer"]
  ) {
    message
  }
}
```

On the root API (`/api/graphql`) you can drop custom roles from any schema in one call by passing
the schema with each role. All roles are dropped in one transaction: if one fails, none are
dropped.

```graphql
mutation {
  drop(
    roles: [
      { schemaId: "pet store", role: "TableAViewer" }
      { schemaId: "other schema", role: "TeamA" }
    ]
  ) {
    message
  }
}
```

The call fails if a schema does not exist or you cannot see it.

> **Note:** Only users with **Manager** or **Owner** role can create, update, or delete custom roles.
> System roles cannot be created or deleted through this API.

**Deleting an RLS role that is still referenced in `mg_roles`** is blocked. Before the role is
dropped, every table it has access to is checked for rows that still name the role in `mg_roles`.
If any such rows are found the operation fails with an error:

> *"Cannot delete role 'X': N row(s) in table 'T' still reference it in mg_roles"*

Clear all `mg_roles` references to the role first (set the field to `null` or reassign to another
role), then retry the drop.

## change schema elements

You can change objects from schema query above and then pass them into the change function.

```graphql
mutation{
    change(
        tables: [...],
        members: [...]
        settings: [...]
        columns: [...]
    ){
        message
    }
}
```

## drop/remove schema elements

Note that settings can be on level of schema, or level of tables. In that later case you need to provide the table as
well.

```graphql
mutation {
  drop(
    tables: ["table1", "table2"]
    members: ["email1", "email2"]
    memberRoles: [{ email: "email3", role: "role1" }]
    settings: [{ key: "key1" }, { key: "key2", table: "table1" }]
    columns: [{ table: "table1", column: "column1" }]
  ) {
    message
  }
}
```


## Table query and mutation functions

Finally, for each table there are the following functions:

- query (has the name of the table)
- `<table>_agg` - aggregate companion query: `count` / `exists` over the (optionally filtered) table
- `<table>_groupBy` - counts, sums and other aggregates per group, also through linked tables, see [grouped counts](#grouped-counts)
- insert - to add rows
- update - to update rows
- save - to insert or if exist update rows
- delete - to remove rows

The aggregate queries are detailed under [query example](#query-example) below.

### query example

A query can be performed by referring to a table name.

For every table there is also an aggregate companion, `<table>_agg`. It gives the `count` and `exists` fields over the
(optionally filtered) table. To count rows per group, use [`<table>_groupBy`](#grouped-counts).

What each aggregate returns can be obfuscated depending on the user's permission level (see
[what each role can query in GraphQL](use_permissions.md#what-each-role-can-query-in-graphql)); e.g.
lower tiers receive bucketed counts instead of exact values.

A simple query combining a row selection and `_agg`:

```graphql
{
  Pet {
    name
    category {
      name
    }
    tags {
      name
    }
  }
  Pet_agg {
    count
    exists
  }
}
```

Query including search. A search finds a row when the text is in one of these places:

* a column of the table itself, or of a table that it inherits from
* the key of a row that a ref or ref_array points to
* any column of an ontology term that the row points to

A search does not look at files, at a refback, or at a link that your role hides.

```graphql
{
  Pet(search: "poo") {
    name
    category {
      name
    }
    tags {
      name
    }
  }
}
```

Query using filters, limit, offset. Note that filter enables quite complex queries using `_or` and `_and` operators.

Field-level filters apply comparison operators directly to individual fields.

```graphql
{
  Pet(
    limit: 1
    offset: 0
    filter: { name: { equals: "pooky" }, weight: { between: [1, 100] } }
  ) {
    name
    category {
      name
    }
    tags {
      name
    }
    weight
  }
}
```

`between` includes both of its ends. `in_bin` takes a list of ranges as text, and leaves out the end of each range: `weight: { in_bin: ["1,100"] }` finds a weight of 1 and not a weight of 100. One end can be empty: `["100,"]`. It works on a number, date, datetime and period, and on an array of these when one element is in the range. A period counts in [whole years](#bins-and-ontology-levels).

Object-level filters apply logical or comparison operators to the object as a whole, rather than to individual fields. 
In this case, `not_equals` compares against the primary key (`name` for Pet).

```graphql
{
  Pet (filter: { not_equals: { name: "pooky" } }) {
    name
  }
}
```

### Grouped counts

`<table>_groupBy` counts the rows of one table per group, live from the data. You can group by values in the linked tables, also behind lists of links, and each row counts once per group. A query on it is a **grouped count**. Use it to count people when the groups sit in their records, samples or visits. Does your app still use the earlier query of the same name, with `count` instead of `_count`? See [an old query in the new form](#an-old-query-in-the-new-form).

Terms:

- The **base table** is the table you count, such as `Patients` in `Patients_groupBy`.
- A **linked table** is a table that the query reaches from the base table through a link, such as `samples`.
- A **dimension** is a value you group by. It can be a column of the base table or of a linked table, or one value reached along several links.
- An **aggregate** is a number per group, on the base table or on a linked table: `_count`, `_sum`, `_avg`, `_min`, `_max`, `_exists` or `_range`.
- A **group** is one combination of dimension values. A grouped count returns a list of groups.

#### The example model

The examples in this section use these tables:

| Table | Columns |
|---|---|
| `Patients` | `id`, `gender` (ontology), `birthYear` (int, with `groupBreaks` `1950,1970,1990`), `enrolled` (date), `ageAtDiagnosis` (period), `diagnosis` (ontology_array), `datasets` (ref_array to `Datasets`), `cohorts` (ref_array to `Cohorts`), `samples` (refback) |
| `Samples` | `id`, `patient` (ref to `Patients`), `type` (ontology), `dataset` (ref to `Datasets`), `volume` (int), `collected` (date), `mutations` (refback) |
| `Mutations` | `id`, `sample` (ref to `Samples`), `gene` (ontology) |
| `Cohorts` | `id`, `dataset` (ref to `Datasets`), `role` (enum: `case`, `control`) |
| `Datasets` | `id`, `name` |

They hold four patients:

| Patient | Samples | `datasets` | `cohorts` | `birthYear` |
|---|---|---|---|---|
| P1 | a tumour sample in dataset D2 and a normal sample in dataset D1 | D1 | C1, the cases of dataset D1 | 1945 |
| P2 | two tumour samples in dataset D2 | D2 | none | 1955 |
| P3 | one tumour sample in dataset D3 | none | none | 1965 |
| P4 | none | none | C1 | 1995 |

The tumour samples of P1 and P2 have a mutation in the gene TP53.

#### A first grouped count

```graphql
{
  Patients_groupBy {
    _count
    samples {
      type { name }
      _count
    }
  }
}
```

```json
{ "Patients_groupBy": [
  { "_count": 1, "samples": { "type": { "name": "normal" }, "_count": 1 } },
  { "_count": 3, "samples": { "type": { "name": "tumour" }, "_count": 4 } },
  { "_count": 1 }
]}
```

- The `_count` of the base table counts distinct patients in the group. The `_count` under `samples` counts distinct samples.
- `samples` is a list, and a list splits: each row of the list makes its own group. In one group a list holds one row, so the GraphQL type shows `samples` as an object.
- P1 counts under tumour and under normal, so the patient counts add up to 5, not 4. Each group is right on its own. Never add groups up. Ask for the [totals](#totals) with a query of their own.
- P4 has no samples and lands in the group `samples: null`. GraphQL leaves null fields out of the response, so that group arrives without the `samples` key. A patient with a sample that has no type is another group: `samples: { type: null }`.
- A query without dimensions returns one group: the total.

In Java, `table.groupBy()`, `table.groupBy(SelectColumn)` and `schema.groupBy("Patients")` return a `Query`, as `agg` does.

#### What can be a dimension

| Column type | As a dimension |
|---|---|
| ref, ref_array, refback, ontology, ontology_array, select, radio, multiselect, checkbox | one group per referenced row |
| enum, enum_array, bool, bool_array | one group per value |
| int, long, decimal, non_negative_int | through bins, from `groupBreaks` in the model or from `breaks` in the query. Without bins, one group per value, on the base table only |
| date, datetime | per year, or through bins |
| period | through bins, in whole years. Without bins, never |
| every other type, such as string, text, email, hyperlink, auto_id and file | never. A column that holds categories belongs in an ontology or an enum |

An array splits: each element makes its own group. A year or a bin answers `{ name label }`, see [the group shape](#the-group-shape).

The fields you select from a ref or an ontology, such as `gender { name }`, are labels. They show the group, and they never change it: two datasets with the same `name` stay two groups. On a linked table, a string is a label too. To show a ref as the model describes it, select the fields that its `refLabel` uses, and format them in the client. To turn a group into a filter, select its key fields: `filter: { samples: { type: { equals: [{ name: "tumour" }] } } }`.

#### Aggregates

An aggregate belongs to the table it is on. A linked table that holds only aggregates does not split groups.

- `_count` counts the distinct rows of its table in the group.
- `_sum { column }` and `_avg { column }` take the numeric columns of their table. Each value counts once, at its own table: the `volume` of a sample counts once, also when the sample has two mutations. The sum of an Int column is a Long, so it cannot overflow. An average is a Float. Both are null for a group where the table has no values.
- `_min { column }` and `_max { column }` give the lowest and the highest number of a column, with the same rules.
- `_exists` is true when the group holds a row of the table.
- `_range { from to }` gives the count in steps of 10, such as 10 to 19, with both ends included. For the roles **range** and **aggregator** the steps are 1 to 10, 11 to 20, so that the range ends at the rounded count. A bin, by contrast, leaves out its end.

This gives the number of samples and their average volume per gender. `samples` holds only aggregates, so it does not split the genders:

```graphql
{
  Patients_groupBy {
    _count
    gender { name }
    samples { _count _avg { volume } }
  }
}
```

Counts are exact, and no group is left out. Only the roles **range** and **aggregator** see each count rounded up to tens. The role **exists** sees no count. Which fields you can use depends on your role, see [what each role can query in GraphQL](use_permissions.md#what-each-role-can-query-in-graphql).

With [row-level security](use_permissions.md#row-level-security), `_groupBy` counts only the rows you may see. In a list, a record does not count either when `_groupBy` groups by a required link of that record and you may not see the linked row.

#### Totals

A total is a query with fewer dimensions. Put it beside the first query in the same request, under its own alias:

```graphql
{
  perType: Patients_groupBy { _count samples { type { name } _count } }
  total: Patients_groupBy { _count samples { _count } }
}
```

```json
{
  "perType": [
    { "_count": 1, "samples": { "type": { "name": "normal" }, "_count": 1 } },
    { "_count": 3, "samples": { "type": { "name": "tumour" }, "_count": 4 } },
    { "_count": 1 }
  ],
  "total": [
    { "_count": 4, "samples": { "_count": 5 } }
  ]
}
```

P1 is in two groups and counts once in the total. For a table with rows, columns and all its totals, ask four queries: with both dimensions, with only the first, with only the second, and with none. Give each query the same filters.

#### Filters

The top-level `filter` is the filter of the row query, written from the base table. It selects rows of the base table. In a nested selection, it does not limit the rows of a linked table that form groups. For `_by` that is different: [a path follows the filter](#a-path-follows-the-filter). This counts, per sample type, the patients who have a tumour sample, and shows all the sample types they have:

```graphql
{
  Patients_groupBy(filter: { samples: { type: { name: { equals: "tumour" } } } }) {
    _count
    samples { type { name } }
  }
}
```

Each link in the selection takes its own `filter`, the row query's filter on that link's table. It limits which rows of that linked table form groups and count in the aggregates, at any depth. This counts, per dataset of the sample, the patients who have a tumour sample in that dataset:

```graphql
{
  Patients_groupBy(filter: { samples: { type: { name: { equals: "tumour" } } } }) {
    _count
    samples(filter: { type: { name: { equals: "tumour" } } }) {
      dataset { id name }
    }
  }
}
```

The top filter drops the patients without a tumour sample. The filter on `samples` sends each patient only through their tumour samples, so P1 counts in D2, the dataset of the tumour sample, and not in D1. Leave out either filter to ask a different question:

| Top filter | Filter on `samples` | `_groupBy` counts |
|---|---|---|
| no | no | every patient, per dataset of any of their samples |
| yes | no | patients with a tumour sample, per dataset of any of their samples |
| no | yes | every patient, per dataset of their tumour samples. Patients without one land in the group without `samples` |
| yes | yes | patients with a tumour sample, per dataset of their tumour samples |

A filter on a link selects a row when at least one row along that link matches. To ask for patients who have each of two things, use `_and` in the top-level `filter`, one block per thing. You can select one list twice under two GraphQL aliases, each with its own filter. Each alias is then its own linked table, and a row of the base table counts once per combination of their rows.

`search` works as in the row query. In a grouped count, `search` and the filter `_search` need **viewer** on the table they search.

#### A dimension as a path: `_by`

In the examples above, the place of a field in the selection is its path. For a column several links away, the answer then gets as deep as the path. `_by` takes the path as an argument instead, and answers one flat object:

```graphql
{
  Patients_groupBy {
    _count
    gene: _by(path: "samples.mutations.gene") { name label }
  }
}
```

```json
{ "Patients_groupBy": [
  { "_count": 2, "gene": { "name": "TP53", "label": "tumor protein p53" } },
  { "_count": 2 }
]}
```

Most queries need only `path`. Each other argument is for one task:

| Argument | Use it to |
|---|---|
| `path` | say which column forms the groups, such as `"samples.dataset"`. With a list of paths, a row counts under every value that any path reaches, see [one dimension along several paths](#one-dimension-along-several-paths) |
| `includingParents` | count an ontology term also under each of its parents, see [counting the parents too](#counting-the-parents-too) |
| `parent` | count only the terms directly below one ontology term, see [a large ontology](#a-large-ontology) |
| `level` | count only the upper levels of an ontology, see [bins and ontology levels](#bins-and-ontology-levels) |
| `breaks` | choose the bins of a number, a date or a period, see [bins and ontology levels](#bins-and-ontology-levels) |
| `groups` | count several values under one name, see [several values as one group](#several-values-as-one-group) |

Give `_by` an alias. The alias is the name of the dimension, and you can use `_by` more than once. `_by` is on every table in the query, and its paths start at the table where you place it.

##### Paths

A path is text: the names of the links with a dot between them, and last the column whose values form the groups. Use the names of the GraphQL API, such as `birthYear` for a column `birth year`.

| Path from `Patients` | Follows |
|---|---|
| `datasets` | the refs of the patient |
| `samples.dataset` | the samples, then their ref to `Datasets` |
| `samples.mutations.gene` | the samples, then their mutations, then the ontology of genes |
| `birthYear` | no link: a number of the patient |

A path through a list counts a row once in every group it reaches. A patient lands in the group with no value only when no path gives it a value. A patient with one typed and one untyped sample counts only under the type.

##### A path follows the filter

A condition on a link in `filter` also limits the linked rows that a path follows. This counts patients per dataset of their tumour samples, and not of their other samples:

```graphql
{
  Patients_groupBy(filter: { samples: { type: { name: { equals: "tumour" } } } }) {
    _count
    dataset: _by(path: "samples.dataset") { name }
  }
}
```

- The condition must stand directly on the link, as `samples` does here. Inside an `_and` or an `_or` before the link, it can be about another sample, so it only selects patients. `filter: { _and: [{ samples: { … } }] }` counts the datasets of all samples of those patients.
- An `_and` or `_or` under the link, `samples: { _or: [ … ] }`, limits the samples.
- A condition on the link that the path ends at only selects rows. With the filter `datasets: { id: { equals: "D1" } }`, the path `datasets` gives all datasets of the patients in D1. The path `samples.type` ends one link later, so with `samples: { type: … }` it gives only that type.
- `search`, and a condition beside the path such as `gender`, only select patients.
- A `_by` inside a link follows the filter of that link: `samples(filter: { … }) { kind: _by(path: "type") { name } }`. Use this to limit the samples and keep all patients.

##### Which paths are allowed

Each step of a path must be a link, and the last step a column that can be a dimension. So `datasets.name` gives an error: end the path at `datasets`. The server checks each path before it runs the query, and the error names the path and the step: `samples.mutatons.gene: Samples has no column mutatons`.

##### The group shape

`_by`, a bin and a year all answer `{ name label }`. `_by` also has `parent`, the name of the parent term, and `definition`. Both have a value when the path ends at an ontology table, also through a plain ref to it, and are null for everything else, named groups included:

| Dimension | `name` | `label` |
|---|---|---|
| a named group | its `name` | its `name` |
| an ontology term | the name of the term | the label of the term, or else its name |
| a ref | the key of the row | the column `name` of the row, if the table has one, or else the key |
| an enum or a bool | the value | the value |
| a bin | its start and its end with a comma between them: `18,65`. An open end is empty: `,18` or `65,` | `18 to 65`, `under 18` or `65 and over` |
| a year | a bin of one year: `2020-01-01,2021-01-01` | `2020` |

For a datetime, the ends of a bin have a time: `2020-01-01T00:00:00,2021-01-01T00:00:00`.

The label of a bin with dates is `before 2000-01-01`, `2000-01-01 to 2010-01-01` or `from 2010-01-01`. A label writes numbers from 10,000 up with commas. A smaller number has no comma, because it can be a year: `1000 to 10,000`.

For a key with several parts, `name` joins the parts with a comma and a space, in the order of the key columns: `LIFELINES, adults`. To show other columns of a ref, or its key columns one by one, select them through the nested field.

##### One dimension along several paths

A patient can belong to a dataset in more than one way: directly, through a sample in that dataset, or through a cohort of that dataset. To count each patient once per dataset, whichever way, give `_by` a list of paths:

```graphql
{
  Patients_groupBy {
    _count
    dataset: _by(path: ["datasets", "samples.dataset", "cohorts.dataset"]) { name label }
  }
}
```

```json
{ "Patients_groupBy": [
  { "_count": 2, "dataset": { "name": "D1", "label": "North" } },
  { "_count": 2, "dataset": { "name": "D2", "label": "East" } },
  { "_count": 1, "dataset": { "name": "D3", "label": "South" } }
]}
```

P1 reaches D1 along three paths and counts there once. P1 also has a sample in D2, so P1 counts in D2 too.

The paths must end at the same table, or at columns of the same type: two enums, two bools, two ints, two dates or two periods. An int with a decimal, or a date with a datetime, gives an error. So do two columns with different `groupBreaks`, unless the query gives `breaks`. This counts patients per year in which they enrolled or gave a sample:

```graphql
{ Patients_groupBy { _count year: _by(path: ["enrolled", "samples.collected"]) { name label } } }
```

##### Several values as one group

`groups` merges values into groups with a name. A row with two values of the same group counts once in that group.

```graphql
{
  Patients_groupBy {
    _count
    kind: _by(path: "samples.type", groups: [
      { name: "cancer", values: ["tumour", "metastasis"] }
      { name: "unknown", values: [null] }
    ]) { name label }
  }
}
```

```json
{ "Patients_groupBy": [
  { "_count": 3, "kind": { "name": "cancer", "label": "cancer" } },
  { "_count": 1, "kind": { "name": "unknown", "label": "unknown" } },
  { "_count": 1, "kind": { "name": "normal", "label": "normal" } }
]}
```

- `values` are the names that the dimension answers without `groups`. `null` stands for "no value".
- A value that is in no group stays a group of its own, such as `normal`.
- A value in two groups gives an error, and so do two groups with one name. You also get an error when a group has the name of a value that the answer holds outside that group.
- Groups come first, in the order you give them. After them come the other values by name, and bins by their start. The group with no value comes last. `orderby` cannot sort by a `_by`, but it can sort by `_count`.

In Java, a path uses the column names of the model, and `_by` is a `SelectColumn`:

```java
schema.groupBy("Patients").select(
    s("_count"),
    s("_by").as("region")
        .paths("datasets", "samples.dataset")
        .groups(group("north", "D1", "D3")));
```

##### A path or a nested selection

| | Nested selection: `samples { type { name } }` | `_by(path: "samples.type") { name }` |
|---|---|---|
| Shape of the answer | as deep as the path | flat, under the alias |
| No sample, and a sample without a type | two groups | one group with no value |
| A condition on `samples` in the top-level `filter` | only selects patients | also limits the samples |
| An aggregate per group on the samples, such as `samples { type { name } _count }` | yes: the tumour samples of the patients in the group | only with `_by` inside `samples`: `samples { kind: _by(path: "type") { name } _count }` |
| An enum, a bool, or a number without bins | the plain value | `{ name label }` |
| Several paths, `groups`, `breaks` | no | yes |
| Sorts by its name with `orderby` | yes | no |

> **Two `_by` through the same list are not tied to the same row.** `_by(path: "samples.type")` next to `_by(path: "samples.dataset")` gives every pair of a type and a dataset that a patient has. P1 then counts under tumour and D1, although the tumour sample of P1 is in D2. To count the pairs that one sample has, use the nested selection: `samples { type { name } dataset { id } }`.

#### Bins and ontology levels

A data modeller declares bins on a number, date or period column with the column property [`groupBreaks`](use_schema.md#groupbreaks). A binned column keeps its name and answers `{ name label }`. `_groupBy` then never groups by the exact value:

```graphql
{ Patients_groupBy { _count birthYear { name label } } }
```

```json
{ "Patients_groupBy": [
  { "_count": 1, "birthYear": { "name": ",1950", "label": "under 1950" } },
  { "_count": 2, "birthYear": { "name": "1950,1970", "label": "1950 to 1970" } },
  { "_count": 1, "birthYear": { "name": "1990,", "label": "1990 and over" } }
]}
```

A bin includes its start and leaves out its end. So `18 to 65` holds 18, and 65 is in the next bin. `orderby` sorts bins by their start, not by the text of their name. A date or a datetime without `groupBreaks` has a bin for each year.

A query chooses its own bins with `breaks` on `_by`, also on a column without `groupBreaks`:

```graphql
{ Patients_groupBy { _count birthYear: _by(path: "birthYear", breaks: ["1960", "1980"]) { name label } } }
```

| Column | `breaks` |
|---|---|
| a number | `["18", "65"]` gives the groups under 18, 18 to 65, and 65 and over |
| a date or a datetime | `["2000-01-01", "2010-01-01"]`, or a number of years: `["5 years"]` |
| a period | `["P0Y", "P18Y", "P65Y"]` |

A period counts in the whole years of its years and months, without its days: `P39Y11M30D` is 39 years. For a period, a label gives the years as numbers: `{ "name": "P18Y,P65Y", "label": "18 to 65" }`.

With a role below **viewer**, each of the `breaks` must be one of the `groupBreaks` of the column. So you can merge the bins of the model, and you cannot split them. The example above needs **viewer**, because 1960 and 1980 are not `groupBreaks` of `birthYear`.

`groups` can name bins. The values are then the names of the bins:

```graphql
{
  Patients_groupBy {
    _count
    age: _by(path: "ageAtDiagnosis", breaks: ["P0Y", "P18Y", "P65Y"], groups: [
      { name: "adult", values: ["P18Y,P65Y"] }
    ]) { name }
  }
}
```

To filter on a bin, give its `name` to `in_bin`, in any table query. So a click on a bar of a chart becomes a filter. `in_bin` works on int, long, decimal, date, datetime and period. It leaves out the end of the bin, and `between` includes both ends:

```graphql
{ Patients_groupBy(filter: { birthYear: { in_bin: [",1950", "1990,"] } }) { _count } }
```

The filters in the table explorer read and write the same text in the URL: `birthYear=1950,1970`, or `birthYear=,1950|1990,` for two bins. There `birthYear=1950..1970` stays the filter `between`. The URL holds a bin only for a column of the table itself, not for a column of a linked table. With a role below **viewer**, both ends of `in_bin` must be `groupBreaks` of the column, or open, and `between` gives an error. See [the notes on roles](use_permissions.md#what-each-role-can-query-in-graphql).

An ontology dimension takes `level: N`, and so does `_by`. Level 1 is the top terms. Each term then counts under its ancestor at level N, and a term above level N stays itself. In the nested selection, `level` allows only labels of the ancestor, such as `name`. With `groups` as well, the values are the terms at that level:

```graphql
{ Patients_groupBy { _count diagnosis(level: 1) { name } } }
```

##### Counting the parents too

With `includingParents: true` on `_by`, a row counts under its term and under each parent of that term. It counts once per term, also when several terms or paths reach that term. The terms come by the column `order` of the ontology, then by name, so a child can come before its parent. On a column that is not an ontology, `includingParents` changes nothing.

```graphql
{ Patients_groupBy { _count diagnosis: _by(path: "diagnosis", includingParents: true) { name label parent definition } } }
```

The count of a term is then the count that the filter `_match_any_including_children` gives for it.

Add `level: N` to count the levels 1 to N only: a term below level N counts under its parents at level N and above, and not under itself. A term in a loop of parents has no level, so it counts under itself and its parents.

With `groups`, the values are all the terms that the row counts under, parents included, so a group can name a parent term.

#### Facets: the options of a filter with their counts

A filter in a user interface shows each option with the number of rows that have it. One query with one `_by` gives that:

```graphql
{
  Patients_groupBy(filter: { gender: { equals: "female" } }) {
    _count
    option: _by(path: "diagnosis", includingParents: true) { name label parent definition }
  }
}
```

Each group is one option. The group without an `option` holds the rows without a value. These filters add one option to the `filter` of a table query, here for a column `x`:

| Kind of option | Filter |
|---|---|
| a term, with `includingParents` or `parent` | `x: { _match_any_including_children: ["name"] }` |
| a term, without `includingParents` and without `level` | `x: { equals: [{ name: "name" }] }` |
| a ref, ref array or refback | `x: { equals: [{ id: "name" }] }`, with the key column of the linked table. A link with a key of several columns has no filter for its `name` |
| an enum | `x: { equals: "name" }` |
| a boolean | `x: { equals: true }`, for the name `true` |
| a bin or a year | `x: { in_bin: ["name"] }` |

A group at level N also holds the children of its term. So options with a `level` need `includingParents`, and then the filter of the first row fits them.

For a path through links, nest the filter along the path: `samples: { type: { _match_any_including_children: ["tumour"] } }` for the path `samples.type`.

For a page with several filters, see [a filter sidebar](#a-filter-sidebar).

##### A large ontology

An ontology such as MedDRA has tens of thousands of terms. Count only the terms that the user sees. Start with the top terms, the most frequent first:

```graphql
{
  Patients_groupBy(orderby: [{ _count: DESC }], limit: 11) {
    _count
    option: _by(path: "diagnosis", includingParents: true, level: 1) { name label }
  }
}
```

When the user opens a term, ask for its children with `parent`:

```graphql
{
  Patients_groupBy(orderby: [{ _count: DESC }], limit: 11) {
    _count
    option: _by(path: "diagnosis", parent: "cardio") { name label }
  }
}
```

- A row counts under a child when it has that child or a term below it. A row with no such term is not in the answer. So a row that has only `cardio` itself is not there either.
- `parent` works only on an ontology, and not together with `level`. `includingParents` changes nothing beside it.
- `limit` counts the groups of the whole `_groupBy`. So each opened term is a `_groupBy` of its own, with its own page.
- Ask for one option more than you show, such as `limit: 11` for 10 options. Then you know whether there is a next page. At the top level, the group of rows without a term takes one place too.
- An option without rows is not in the answer. When the user changes another filter, ask the same questions with the new `filter`: options with 0 rows go, and options that have rows again come back.

A long list of refs works in the same way, with only `path` and `limit`.

#### Order and paging

Groups come ordered by their dimensions, nulls last. `orderby` takes `_count` and the dimensions and labels that the query selects, nested as in the selection. It takes the names of the fields, also when the selection gives them an alias. `limit` and `offset` count groups. A grouped count with more than 250,000 groups gives an error, because the server must hold all groups in memory. Use fewer dimensions, a higher `level`, a `filter` or a `limit`. The top 20 genes by number of patients:

```graphql
{
  Patients_groupBy(orderby: [{ _count: DESC }], limit: 20) {
    _count
    samples { mutations { gene { name } } }
  }
}
```

The group of patients without samples is a group like any other, so it can be one of the 20.

An ontology in a grouped count also has `order`, so you can sort its terms in ontology order:

```graphql
{ Patients_groupBy(orderby: [{ gender: { order: ASC } }]) { _count gender { name order } } }
```

#### Use cases

##### A filter sidebar

A page shows a table with filters beside it, and each option of a filter shows its number of rows. As in a web shop, that number is what the user gets by selecting only that option in this filter, while the *other* filters stay as they are. So the count of each filter leaves out the condition of that filter itself, and has the conditions of all others.

Ask one `_groupBy` per list. A list is a filter without a tree, the top terms of an ontology, or the children of one term that the user opened. This example uses the pet store. The user selected the category "cat" and the tag "colors", and opened "colors":

```graphql
{
  category: Pet_groupBy(filter: { tags: { _match_any_including_children: ["colors"] } }, orderby: [{ _count: DESC }], limit: 11) {
    _count
    option: _by(path: "category") { name label }
  }
  tags: Pet_groupBy(filter: { category: { name: { equals: "cat" } } }, orderby: [{ _count: DESC }], limit: 11) {
    _count
    option: _by(path: "tags", includingParents: true, level: 1) { name label }
  }
  colors: Pet_groupBy(filter: { category: { name: { equals: "cat" } } }, orderby: [{ _count: DESC }], limit: 11) {
    _count
    option: _by(path: "tags", parent: "colors") { name label }
  }
  weight: Pet_groupBy(filter: {
    category: { name: { equals: "cat" } }
    tags: { _match_any_including_children: ["colors"] }
  }) {
    _count
    option: _by(path: "weight", breaks: ["1", "5"]) { name label }
  }
}
```

The example is one request, so that you can try it. In a page, send each list in its own request. MOLGENIS runs the grouped counts of one request one after another, so a fast list would wait for a slow one.

- **One `_by` per `_groupBy`.** Two of them give a count per combination, such as "cat and red", and not two lists.
- **The user selects an option.** Add its [filter](#facets-the-options-of-a-filter-with-their-counts) to the rows of the table and to the lists of all other filters, and ask those lists again. The lists of the same filter keep their numbers.
- **The user asks for more options.** Ask that list again with a higher `limit`. The rules for the extra option are under [a large ontology](#a-large-ontology).
- **Rows without a value.** Leave out the group without an `option`, or show it as "no value".
- **A selected option that is not in the answer.** It has no rows, or it is not on the page. Keep it visible, so that the user can clear it. Get its number from `Pet_agg`, with the conditions of the other filters and that one option.
- **Which terms can open.** `Tag(filter: { name: { equals: ["colors", "species"] } }) { name children(limit: 1) { name } }` tells which terms have children. The answer does not depend on the filters, so ask it once per term.
- **Search in a list of refs.** Put a filter on the nested link: `Pet_groupBy(limit: 11) { _count category(filter: { name: { like: "ca" } }) { name } }`.
- **Search in an ontology.** Find the terms in the ontology table. Then count each term that you show with `Pet_agg`.

Two filters can be on the same linked table, such as the type and the volume of the samples of `Patients`. Then put the condition of the other filter directly on the link: `samples: { volume: { between: [5, 10] } }`. The options for `samples.type` are then the types of the samples with that volume. The count of an option is the number of patients that you get when you add the type to the same `samples` block.

##### A dashboard

A dashboard shows one chart per dimension, plus the total. Give each query the same `filter`. Each chart is its own query, so its bars do not split by the dimensions of the other charts:

```graphql
{
  total: Patients_groupBy { _count }
  gender: Patients_groupBy(orderby: [{ gender: { order: ASC } }]) { _count gender { name label order } }
  diagnosis: Patients_groupBy(orderby: [{ _count: DESC }], limit: 11) { _count diagnosis { name label } }
  birthYear: Patients_groupBy { _count birthYear { name label } }
}
```

- Ask for one group more than you show, such as `limit: 11` for 10 bars. Then you know whether there is a next page.
- A click on a bar adds its `name` to the filter of each query, such as `gender: { name: { equals: "assigned female at birth" } }` for a term and `birthYear: { in_bin: ["1950,1970"] }` for a bin. The chart of that same dimension usually leaves out its own click, so it keeps showing the other bars.

##### A web shop of variables

A researcher picks variables and sees how many participants have data, per variable and collection event. When a table already holds these counts, `_groupBy` adds them up with `_sum`. This example needs a table `VariableCounts` with the columns `variable`, `collectionEvent` and `numberOfParticipants`:

```graphql
{
  cells: VariableCounts_groupBy {
    _sum { numberOfParticipants }
    variable { name }
    collectionEvent { name }
  }
  perEvent: VariableCounts_groupBy {
    _sum { numberOfParticipants }
    collectionEvent { name }
  }
}
```

Each cell is right on its own. The second query adds up the counts of all variables of an event, so a participant with data on two variables is in that sum twice. To count participants once per event, count the participants themselves. A sum needs **viewer**, see [the notes on roles](use_permissions.md#what-each-role-can-query-in-graphql).

##### Lens

A Lens query asks for the number of patients and samples, and for the numbers in each chart. A server can answer it with grouped counts on `Patients` under one filter, and grouped counts on `Samples` under the matching filter. Each `_by` is one entry of a Lens mapping, which maps the values in the database to the values in the Lens catalogue:

```graphql
{
  patients: Patients_groupBy { _count }
  samples: Samples_groupBy { _count }
  gender: Patients_groupBy {
    _count
    gender: _by(path: "gender", groups: [
      { name: "female", values: ["assigned female at birth"] }
      { name: "male", values: ["assigned male at birth"] }
    ]) { name }
  }
  age: Patients_groupBy {
    _count
    age: _by(path: "ageAtDiagnosis", breaks: ["P0Y", "P10Y", "P20Y", "P30Y", "P40Y", "P50Y", "P60Y", "P70Y", "P80Y"]) { name label }
  }
  sampleKind: Samples_groupBy {
    _count
    kind: _by(path: "type", groups: [{ name: "cancer", values: ["tumour", "metastasis"] }]) { name }
  }
}
```

A Lens filter on an age range is `in_bin` with the name of the bin, such as `P40Y,P50Y`. It holds everyone aged 40 to 49.

- A patient with two diagnoses counts in the bars of both, as Lens expects.
- A filter on samples goes into both filters: it selects the patients with such a sample, and it limits the samples that count.
- Lens expects all diagnoses of the patients that match, also when the filter is on a diagnosis. The path `diagnosis` ends at that link, so it keeps them all. For a longer path, put the condition in an `_and`, see [a path follows the filter](#a-path-follows-the-filter).
- To count a missing value in a group, add `null` to its `values`. A value that is in no group keeps its own name.
- Counts follow the role of the user. Below **count**, they are rounded up to tens.

##### Beacon

A Beacon query asks how many individuals match, per dataset and in total. The three paths of [one dimension along several paths](#one-dimension-along-several-paths) answer it, next to a total that counts each patient once, also a patient in two datasets or in none. Counts follow the role of the user, as in every grouped count.

With a variant in the query, a patient counts in a dataset only when the sample that carries the variant is in that dataset. So start at the mutations. The top filter keeps the mutations in TP53. `sample { patient { _count } }` counts each patient once per dataset, and does not split the groups:

```graphql
{
  Mutations_groupBy(filter: { gene: { name: { equals: "TP53" } } }) {
    dataset: _by(path: "sample.dataset") { name }
    sample { patient { _count } }
  }
}
```

With a cohort role as well, the dataset must hold both the sample with the variant and a cohort where the patient has that role. Ask for both datasets:

```graphql
{
  Mutations_groupBy(filter: {
    gene: { name: { equals: "TP53" } }
    sample: { patient: { cohorts: { role: { equals: "case" } } } }
  }) {
    ofSample: _by(path: "sample.dataset") { name }
    ofRole: _by(path: "sample.patient.cohorts.dataset") { name }
    sample { patient { _count } }
  }
}
```

Read the groups where both names are equal: each gives the count of that dataset. You cannot add these up to a total, because a patient in two datasets is in two of them.

#### Several slow grouped counts

MOLGENIS runs the grouped counts in one GraphQL request one after another. Do you need several slow grouped counts? Send each one in its own request, at the same time. The server runs at most 6 grouped counts at once by default, and the others wait in line.

When someone saves rows between two grouped counts, their counts may not match.

#### Indexes for a grouped count

A grouped count over millions of rows can need an index on the table it passes through. A data modeller declares one with the table property [`indexes`](use_schema.md#indexes), in the schema editor, in molgenis.csv, or in the `change` mutation: `change(tables: { name: "Records", indexes: ["instrument,participant", "collection event,instrument,participant"] })`. Per entry, give the dimensions in order, then the column that leads one step toward the base table. Use the column names of the model, such as `collection event`, not the GraphQL names. MOLGENIS creates the indexes when the schema is saved. When a grouped count times out and an entry that is not declared yet would serve it, the error proposes that entry.

#### What a grouped count cannot do

- It cannot reach a table that points at the current table without a refback in the model. Add a refback column to follow such a link.
- It counts each row under a term and all its parents only with `includingParents` on `_by`, not in the nested selection.
- It cannot give subtotals in the same answer. Ask for them with a second query.
- It cannot return more than 250,000 groups.
- It cannot count the rows per value of a text column, or of a list of texts. Move the categories to an ontology or an enum.
- It cannot count a table without a key, because it counts each row once by its key. Such a table has no `<table>_groupBy`.
- It cannot stand inside a query for rows. Ask it beside that query, in the same request.

#### An old query in the new form

An earlier query had the same name, `<table>_groupBy`, and another form. It counted joined rows, so a patient with two tumour samples counted twice under tumour. To move an app to the new form, change these parts of its queries:

| Old | New |
|---|---|
| `Pet_groupBy { count tags { name } }` | `Pet_groupBy { _count tags { name } }`. The old `count` gives an error for an unknown field |
| `Pet_groupBy { _sum { weight } tags { name } }` | the same query. It needs **viewer** now, also when it groups by an ontology |
| `Pet { name orders_groupBy { count } }` | a query on the linked table: `Order_groupBy { _count pet { name } }`. A pet without orders is not in that answer |
| a group per date | a group per year, `enrolled { name label }`, or per bin with `groupBreaks` or `breaks` |
| a number of a linked table as a group | the same column with `groupBreaks` in the model or `breaks` on `_by` |
| `table.groupBy().select(s("count"), …)` in Java | `table.groupBy().select(s("_count"), …)` |

> **An old query that asks only `_sum` keeps running for a user with viewer, and its numbers can change.** When it groups through a list, the old query added a value again for each joined row. The new query adds each value once per group.

Look at these differences in the answer too:

- Two linked rows with the same label, such as two countries with one name, are two groups. The old query made them one group.
- The groups have another order. Sort them with `orderby`, or in the client.
- With a role below **viewer**, a filter on a text, a number or a date gives an error, except `in_bin` with ends at the `groupBreaks` of the column. A search gives an error too. See [what each role can query in GraphQL](use_permissions.md#what-each-role-can-query-in-graphql).
- A busy server can answer with HTTP status 503, see [the time limit](#time-limit-of-a-grouped-count).

### Time limit of a grouped count

A `<table>_groupBy` query stops after 10 seconds and says why.
Its `timeout` argument sets another limit, in whole seconds.

```graphql
{
  Pet_groupBy(timeout: 60) {
    _count
    category { name }
  }
}
```

- Anyone may set a limit of 10 seconds or less.
- A limit above 10 seconds needs the role Manager of the schema, or admin. A user with a lower role gets an error that names the role. The engine never lowers the limit without telling you.
- No limit may exceed the server maximum, 600 seconds by default. The system administrator sets it with the environment variable `MOLGENIS_GROUP_BY_MAX_TIMEOUT_SECONDS`. A larger value gets an error that gives the maximum.
- The timeout error names the limit that applied.
- The timeout error also says that a Manager of the schema or an admin can run the query with a longer limit, up to the server maximum.
- The server runs at most 6 grouped counts at once by default, so slow grouped counts do not take every database connection. The system administrator sets the number with the environment variable `MOLGENIS_GROUP_BY_MAX_CONCURRENT`. A grouped count that arrives when the server is busy waits in line, first come first served, for at most its time limit. Once it runs, it gets its full time limit. A grouped count that waited its whole limit is refused with an error that gives the number. Try again later.
- A grouped count that is refused because the server is busy, or that reaches its time limit, answers with HTTP status 503. A grouped count that waited can be sent again later. A grouped count that reached its time limit needs a `filter`, fewer dimensions or a longer `timeout`. Other errors answer with status 400.

### Fragments

To simplify common queries, the API provides GraphQL fragments for each table. These fragments automatically expand to include all fields of the table.

For columns of type `ref`, `ref_array`, `ontology`, or `ontology_array`, the fragment also includes the primary key (i.e., key=1) of the referenced table. This allows you to seamlessly query related tables without manually specifying nested fields.

Note: these fragments are a server-side extension. GraphQL editors like GraphiQL may show validation warnings for unknown fragments, but the queries will execute correctly.

#### Example 1: Basic usage
```graphql
{
  Pet (filter: { not_equals: { name: "pooky" } }) {
    ...PetAllFields
  }
}
```

#### Example 2: Querying nested references
```graphql
{
  Order(filter: { equals: { orderId: "ORDER:..." } }) {
    ...OrderAllFields2
  }
}
```

Depth variants are available for each table:
- `...{Table}AllFields` - all fields, references include primary key only (depth 1)
- `...{Table}AllFields2` - references expanded to depth 2
- `...{Table}AllFields3` - references expanded to depth 3

### mutation example

Every mutation accepts the same object that you can retrieve via queries. This makes it easy to implement retrieve, and
then update mutations.

example insert

```graphql
mutation {
  insert(Pet: { name: "mickey", category: { name: "cat" }, weight: 10.0 }) {
    message
  }
}
```

update, save, delete work exactly the same.

### transactions

All data mutations in one request are executed in a single database transaction: either all of them
succeed, or none of them is applied. Data mutations are:

- insert, update, save and delete, for one or more tables
- truncate, to remove all rows from one or more tables

You can combine multiple tables in one mutation, and multiple mutations in one request. They are
executed in the order in which they are written, so a mutation sees the changes of the mutations
before it. Foreign key ('ref') checks are done at end of transaction. 
To use the same mutation more than once, give it an alias.

For example, remove all orders and a pet, and add a category that is used by a pet inserted in the
same request:

```graphql
mutation {
  truncate(tables: ["Order"]) {
    message
  }
  delete(Pet: { name: "tom" }) {
    message
  }
  insert(Category: { name: "fish" }) {
    message
  }
  insertPet: insert(Pet: { name: "nemo", category: { name: "fish" }, weight: 0.1 }) {
    message
  }
}
```

If one of the mutations fails, all changes of the request are rolled back, the remaining mutations
are skipped and the response contains the error.

Data mutations cannot be combined with other mutations, such as `change`, `drop` or `signin`. Such a
request is rejected without executing anything:

```json
{
  "errors": [
    {
      "message": "Data mutations (truncate, insert, save, update, delete) cannot be combined with other mutations: change"
    }
  ]
}
```

Send schema changes in a separate request before the data mutations that depend on them.
`truncate(tables: [...], async: true)` runs as a background task outside the transaction, so it can
only be used on its own.

## Implementation hints

Below some implementation hints

### Javascript

Note that there are many javascript libraries to ease this process. We here use an example using a
simple [graphql-request](https://github.com/prisma-labs/graphql-request) library. When using javascript, you can use
wildcards to pass a json object in combintation with your query. Example:

```javascript
//untested
import { request } from "graphql-request";

const row = { name: "mickey", category: { name: "cat" } };
let query = `mutation insert($row: [PetInput]) {
  insert(Pet: $row) {
    message
  }
}`;

client
  .request(query, { Pet: row })
  .then((data) => console.log(data))
  .catch((error) => console.log(error));
```

### Example querying the Pet Store

Go to the [Pet Store playground](https://emx2.dev.molgenis.org/pet%20store/graphql-playground/).

Get the name of all the pets

```graphql
{
  Pet {
    name
  }
}
```

<small>Tip: if you use ctrl + space inside the curlybraces of, in this case, Pet, you get autocomplete on its properties.</small>

Get only the pet named Pooky

```graphql
{
  Pet(filter: { name: { equals: "pooky" } }){
    name,
    status,
    weight,
    photoUrls
  }
}
```

Get all the pets that have the letter K in them

```graphql
{
  Pet(filter: { name: { like: "k" } }){
    name,
    status,
    weight,
    photoUrls
  }
}
```

Get all the pets that have the letter k and are sold

```graphql
{
  Pet(filter: { name: { like: "k" }, _and: { status: { like: "sold" } } } ) {
    name,
    status,
    weight,
    photoUrls
  }
}
```

You can also filter the subsets in your result.
Given the pet Spike in the petstore, he has two tags:

```graphql
{
  Pet(filter: {name: {equals: "spike"}}) {
    name,
    tags {
      name
    }
  }
}
```

Results in:

```json
{
  "data": {
    "Pet": [
      {
        "name": "spike",
        "tags": [
          {
            "name": "red"
          },
          {
            "name": "green"
          }
        ]
      }
    ]
  }
}
```

If you only want to have the green tag in your result, you can also apply a filter on tags.

example:

```graphql
{
  Pet(filter: {name: {equals: "spike"}}) {
    name,
    tags(filter: {name: {equals: "green"}}) {
      name
    }
  }
}
```

Will return:

```json
{
  "data": {
    "Pet": [
      {
        "name": "spike",
        "tags": [
          {
            "name": "green"
          }
        ]
      }
    ]
  }
}
```

## GraphQL endpoints for apps

When you deploy an 'app' (see https://github.com/molgenis/molgenis-emx2/tree/master/apps), a GraphQL
endpoint is automatically served relative to where the app runs:

- You will find a 'graphql' endpoint automatically served within the root of your app so to easy program against it
- In case of serving app in a schema, you will get 'schema' graphql endpoint, e.g. https://emx2.dev.molgenis.org/pet%20store/tables/
- In case of serving the app in 'central' you will get 'database' graphql endpoint, e.g. https://emx2.dev.molgenis.org/apps/central/

<br />
<br />

## GraphQL JavaScript Library (Query EMX2)

Inside the molgenis-components library there is library to make
querying emx2 with graphQL a breeze.

### Installation

Given the fact that you have an application under the app folder like so:

`%root%/apps/%myApp%`
(substitute myApp / root for the correct paths)

Go to the `package.json` inside the `%myApp%` folder.

add the following to the dependancies section

```json
  "dependencies": {
    ...other things you might have,
    "molgenis-components": "*"
  }
```

Then open a terminal and type in `pnpm install`.

> sometimes you may need to build molgenis-components locally. Go into the molgenis-components folder inside the apps directory. Open a terminal and type `pnpm build`

Now you can import the library as follows:

`import { QueryEMX2 } from "molgenis-components";`

Now you have access to the QueryEMX2 class!

### Usage

Create a new connection:

`const query = new QueryEMX2('graphQLEndpoint')`

Where graphQLEndpoint is the endpoint of the API. Usually `'graphql'`

The way it works is with _function chaining_.

To proceed we have to specify a table:

`query.table('MyTable')`

Add a selection, this can either be an array of strings or a single string, or blank to get everything.

`query.select(["id", "name"])`

You can even query nested properties using the _dot_ notation, just like how you would access a JSON object.

`query.select(["id", "name", "refTable.id", "refTable.name"])`

to get the results:

`const results = await query.execute()`

> For debugging purposes you can use `query.getQuery()` to see how to graphQL query has been formed.

#### Filters

When you specify a table using `.table("MyTable")` MyTable is in the case of QueryEMX2 seen as 'root' table.

When you want to filter on the _root_ table you can use the `.where()` function for an _and_ clause and `orWhere()` function for a _or_ clause.

Then you combine that with an operator function that takes the filter value as an argument.

the following function are available:

- find(value)
- search(value)
- equals(value)
- in(value) / orLike(value) — custom type that produces a bracket-style query, e.g. `{ like: ["red", "green"] }`
- like(value)
- notLike(value)
- triagramSearch(value)
- textSearch(value)
- between(value)
- notBetween(value)
- _is_null - use this filter to find null (true) or not null (false) values
- _match_any(value)
- _match_all(value)
- _match_path(name) - use to filter ontology terms, = or(match_any_including_children(name),match_any_including_parents(name))
- _match_any_including_children(name) - use this to filter in ontology columns matching also when overlap exists in children of 'name' term
- _match_any_including_parents(name) - use this to filter in ontology columns matching also when overlap exists in parents of 'name' term

If you want to filter a ref/mref/categorial or any other 'nested' table result, use:

`filter` for _and_ clause <br />
`orFilter` for _or_ clause

which will apply the filters on that table.

### Examples

**Multiple or Query**

```javascript
const query = new QueryEMX2("graphql")
      .table("Biobanks")
      .select(["id", "name"])
      .where("name")
      .like("Dresden")
      .orWhere("country.name")
      .like("DE")
      .orWhere("collections.name")
      .like("covid")
      .orWhere("collections.materials.name")
      .like("covid")
      .getQuery();
```

Output:

```graphql
{
Biobanks(filter: { _and: [ { name: { like: "Dresden" } } ], _or: [ { country: { name: { like: "DE" } } }, { collections: { name: { like: "covid" } } }, { collections: { materials: { name: { like: "covid" } } } } ] }) {
    id,
    name
  }
}
```

**Nested Query**

```javascript
const basic = ["id", "name"];
const selection = [
  ...basic,
  {
    LayerA: [
      ...basic,
      {
        layerB: [
          ...basic,
          {
            layerC: [...basic],
          },
        ],
      },
    ],
  },
];

const query = new QueryEMX2("graphql")
  .table("NestedExample")
  .select(selection)
  .filter("layerC.name")
  .like("nameOfC")
  .getQuery();
```

Output:

```graphql
{
NestedExample {
    id,
    name,
    layerA {
        id,
        name,
        layerB {
            id,
            name,
            layerC(filter: { _and: [ { name: { like: "nameOfC" } } ] }) {
                id,
                name
            }
        }
    }
  }
}
```

Limit, orderBy

```javascript
    const query = new QueryEMX2("graphql")
      .table("Biobanks")
      .select(["id", "name"])
      .where("name")
      .like("UMC")
      .limit("biobanks", 100)
      .orderBy("biobanks", "name", "asc")
      .getQuery();
```

Output:

```graphql
{
Biobanks(limit: 100, orderby: { name: ASC }, filter: { _and: [ { name: { like: "UMC" } } ] }) {
    id,
    name
  }
}
```

Filter on nested properties

```javascript
const query = new QueryEMX2("graphql")
  .table("Biobanks")
  .select(["id", "name"])
  .where("collections.id")
  .like("eric")
  .where("collections.name")
  .like("Lifelines")
  .getQuery();
```

Output:

```graphql
{
Biobanks(filter: { _and: [ { collections: { id: { like: "eric" } } }, { collections: { name: { like: "Lifelines" } } } ] }) {
    id,
    name
  }
}

```
