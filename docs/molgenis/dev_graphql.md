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
- `<table>_groupBy` - grouped `count` and numeric aggregates (`sum`, …) per column or referenced table
- `<table>_cube` - distinct counts per group, also through linked tables, see [cube](#cube-count-rows-per-group)
- insert - to add rows
- update - to update rows
- save - to insert or if exist update rows
- delete - to remove rows

The aggregate companions are detailed under [query example](#query-example) below.

### query example

A query can be performed by referring to a table name.

For every table, two aggregate companions are also available:

- `<table>_agg` — exposes the `count` and `exists` fields over the (optionally filtered) table.
- `<table>_groupBy` — returns `count` and numeric aggregates (`sum`, …) grouped by one or more
  columns or referenced tables.

What each aggregate returns can be obfuscated depending on the user's permission level (see
[what each role can query in GraphQL](use_permissions.md#what-each-role-can-query-in-graphql)); e.g.
lower tiers receive bucketed counts instead of exact values.

A simple query combining a row selection, `_agg` and `_groupBy`:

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
  Pet_groupBy {
    sum{weight},
    count,
    tags{name}
  }
}
```

Query including search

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

### Cube: count rows per group

> **Beta.** The form of the query and of the answer will change in a later release. You will then have to change the queries of an app that uses `<table>_cube`.

`<table>_cube` counts the rows of one table per group, live from the data. You can group by values in the linked tables, also behind lists of links, and each row counts once per group. Use it to count people when the groups sit in their records, samples or visits. `<table>_groupBy` counts joined rows, so a patient with two tumour samples counts twice there, and once in a cube.

Terms:

- The **base table** is the table you count, such as `Patients` in `Patients_cube`.
- A **linked table** is a table that the cube reaches from the base table through a link, such as `samples`.
- A **dimension** is a value you group by. It can be a column of the base table or of a linked table.
- An **aggregate** is a number per group, on the base table or on a linked table: `_count`, `_sum`, `_avg`, `_min`, `_max`, `_exists` or `_range`.
- A **group** is one combination of dimension values. A cube returns a list of groups.

#### A first cube

Take four patients and their samples: P1 has a tumour and a normal sample, P2 has two tumour samples, P3 has one tumour sample, and P4 has none.

```graphql
{
  Patients_cube {
    _count
    samples {
      type { name }
      _count
    }
  }
}
```

```json
{ "Patients_cube": [
  { "_count": 1, "samples": { "type": { "name": "normal" }, "_count": 1 } },
  { "_count": 3, "samples": { "type": { "name": "tumour" }, "_count": 4 } },
  { "_count": 1 }
]}
```

- The `_count` of the base table counts distinct patients in the group. The `_count` under `samples` counts distinct samples.
- `samples` is a list, and a list splits: each row of the list makes its own group. In one group a list holds one row, so the cube type shows `samples` as an object.
- P1 counts under tumour and under normal, so the patient counts add up to 5, not 4. Each group is right on its own. Never add groups up. Ask for the [totals](#totals) with a cube of their own.
- P4 has no samples and lands in the group `samples: null`. GraphQL leaves null fields out of the response, so that group arrives without the `samples` key. A patient with a sample that has no type is another group: `samples: { type: null }`.
- A cube without dimensions returns one group: the total.

In Java, `table.cube()`, `table.cube(SelectColumn)` and `schema.cube("Patients")` return a `Query`, as `agg` and `groupBy` do.

#### What can be a dimension

| Column type | As a dimension |
|---|---|
| ref, ref_array, refback, ontology, ontology_array, select, radio, multiselect, checkbox | one group per referenced row. The fields you select from it, such as `country { name }`, are labels, so two countries with the same name stay two groups |
| enum, enum_array, bool, bool_array | one group per value |
| int, long, decimal, non_negative_int | through bins declared with `groupBreaks`. Without bins, one group per value, on the base table only |
| date, datetime | per year, or through bins declared with `groupBreaks` |
| period | through bins declared with `groupBreaks`, in whole years |
| every other type, such as string, text, email, hyperlink, auto_id and file | never. A column that holds categories belongs in an ontology or an enum |

An array splits: each element makes its own group. On a linked table, a string is a label: you can select it, and the key of the linked row makes the groups. A year or a bin answers `{ name label }`, see [bins and ontology levels](#bins-and-ontology-levels).

#### Aggregates

An aggregate belongs to the table it is on. A linked table that holds only aggregates does not split groups.

- `_count` counts the distinct rows of its table in the group.
- `_sum { column }` and `_avg { column }` take the numeric columns of their table. Each value counts once, at its own table: a participant's `weight` counts once, also with two records, and each record's `score` counts once. The sum of an Int column is a Long, so it cannot overflow. An average is a Float. Both are null for a group where the table has no values.
- `_min { column }` and `_max { column }` give the lowest and the highest number of a column, with the same rules.
- `_exists` is true when the group holds a row of the table.
- `_range { from to }` gives the count in steps of 10, such as 10 to 19, with both ends included. For the roles **range** and **aggregator** the steps are 1 to 10, 11 to 20, so that the range ends at the rounded count. A bin, by contrast, leaves out its end.

```graphql
{
  Participants_cube {
    _count
    _avg { weight }
    records { instrument { name } _count _sum { score } }
  }
}
```

Counts are exact, and a cube leaves no group out. Only the roles **range** and **aggregator** see each count rounded up to tens. The role **exists** sees no count. Which fields you can use depends on your role, see [what each role can query in GraphQL](use_permissions.md#what-each-role-can-query-in-graphql).

With [row-level security](use_permissions.md#row-level-security), a cube counts only the rows you may see. In a list, a record does not count either when the cube groups by a required link of that record and you may not see the linked row.

#### Totals

A total is a cube with fewer dimensions. Put it beside the first cube in the same request, under its own alias:

```graphql
{
  perType: Patients_cube {
    _count
    samples { type { name } _count }
  }
  total: Patients_cube {
    _count
    samples { _count }
  }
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

P1 is in two groups and counts once in the total. For a table with rows, columns and all its totals, ask four cubes: with both dimensions, with only the first, with only the second, and with none. Give each cube the same filters. When someone saves rows between two cubes, a total may not match its groups. See [several slow cubes](#several-slow-cubes).

#### Filters

The top-level `filter` is the filter of the row query, written from the base table. It selects rows of the base table, and it does not limit the rows of a linked table that form groups. This counts, per instrument, the participants who did BP, and shows all instruments they did:

```graphql
{
  Participants_cube(filter: { records: { instrument: { name: { equals: "BP" } } } }) {
    _count
    records { instrument { name } }
  }
}
```

Each link in the selection takes its own `filter`, the row query's filter on that link's table. It limits which rows of that linked table form groups and count in the aggregates, at any depth. This counts, per instrument, the participants who did that instrument in event 1A:

```graphql
{
  Participants_cube {
    _count
    records(filter: { collectionEvent: { name: { equals: "1A" } } }) {
      instrument { name }
    }
  }
}
```

A row of the base table without a matching record lands in the group without `records`, so that group means "no matching records". To ask for participants who have each of two things, use `_and` in the top-level `filter`, one block per thing. You can select one list twice under two GraphQL aliases, each with its own filter. Each alias is then its own linked table, and a row of the base table counts once per combination of their rows. `search` works as in the row query. In a cube, `search` and the filter `_search` need **viewer** on the table they search.

#### Order and paging

Groups come ordered by their dimensions, nulls last. `orderby` takes `_count` and the dimensions and labels that the query selects, nested as in the selection. It takes the names of the fields, also when the selection gives them an alias. `limit` and `offset` count groups. A cube with more than 250,000 groups gives an error, because the server must hold all groups in memory. Use fewer dimensions, a higher `level`, a `filter` or a `limit`. The top 20 genes by number of patients:

```graphql
{
  Patients_cube(orderby: [{ _count: DESC }], limit: 20) {
    _count
    samples { mutations { gene { name } } }
  }
}
```

The group of patients without samples is a group like any other, so it can be one of the 20.

An ontology's cube type also has `order`, so you can sort its terms in ontology order: `Patients_cube(orderby: [{ diagnosis: { order: ASC } }]) { _count diagnosis { name order } }`.

#### Bins and ontology levels

A data modeller declares bins on a number, date or period column with the column property [`groupBreaks`](use_schema.md#groupbreaks):

- breaks for a number: `18,65` gives the groups under 18, 18 to 65, and 65 and over;
- breaks for a date: `2000-01-01,2010-01-01`;
- a period for a date: `5 years`;
- breaks for a period: `P0Y,P18Y,P65Y`. A period counts in the whole years of its years and months, without its days.

A binned column keeps its name in the cube type and answers `{ name label }`. A cube then never groups by the exact value.

- `name` is the start and the end of the bin with a comma between them: `18,65`. The bin includes its start and leaves out its end. An open end is empty: `,18` or `65,`.
- `label` is a text to show: `18 ≤ x < 65`, `x < 18` or `x ≥ 65`. For a period it gives the years as numbers: `{ "name": "P18Y,P65Y", "label": "18 ≤ x < 65" }`.

A date without `groupBreaks` has a bin for each year, with the year as its label: `{ "name": "2020-01-01,2021-01-01", "label": "2020" }`. `orderby` sorts bins by their start, not by the text of their name.

To filter on a bin, give its `name` to `in_bin`, in any table query. So a click on a bar of a chart becomes a filter:

```graphql
{ Patients_cube(filter: { age: { in_bin: [",18", "65,"] } }) { _count } }
```

The filters in the table explorer read and write the same text in the URL: `age=18,65`, or `age=,18|65,` for two bins. There `age=18..65` stays the filter `between`. The URL holds a bin only for a column of the table itself, not for a column of a linked table.

An ontology dimension takes `level: N`. Level 1 is the top terms. Each term then counts under its ancestor at level N, and a term above level N stays itself. With `level:`, select only labels of the ancestor, such as `name`:

```graphql
{ Patients_cube { _count diagnosis(level: 2) { name } } }
```

#### Several slow cubes

MOLGENIS runs the cubes in one GraphQL request one after another. Do you need several slow cubes? Send each one in its own request, at the same time. The server runs at most 3 cubes at once by default, and the others wait in line.

When someone saves rows between two cubes, their counts may not match.

#### Indexes for a cube

A cube over millions of rows can need an index on the table it passes through. A data modeller declares one with the table property [`indexes`](use_schema.md#indexes), in the schema editor, in molgenis.csv, or in the `change` mutation: `change(tables: { name: "Records", indexes: ["instrument,participant", "collection event,instrument,participant"] })`. Per entry, give the dimensions in order, then the column that leads one step toward the base table. Use the column names of the model, such as `collection event`, not the GraphQL names. MOLGENIS creates the indexes when the schema is saved. When a cube times out and an entry that is not declared yet would serve it, the error proposes that entry.

### Cube time limit

A `<table>_cube` field counts distinct rows per group. It stops after 10 seconds and says why.
Its `timeout` argument sets another limit, in whole seconds.

```graphql
{
  Pet_cube(timeout: 60) {
    _count
    category { name }
  }
}
```

- Anyone may set a limit of 10 seconds or less.
- A limit above 10 seconds needs the role Manager of the schema, or admin. A user with a lower role gets an error that names the role. The engine never lowers the limit without telling you.
- No limit may exceed the server maximum, 600 seconds by default. The system administrator sets it with the environment variable `MOLGENIS_CUBE_MAX_TIMEOUT_SECONDS`. A larger value gets an error that gives the maximum.
- The timeout error names the limit that applied.
- The timeout error also says that a Manager of the schema or an admin can run the cube with a longer limit, up to the server maximum.
- The server runs at most 3 cubes at once, so slow cubes do not take every database connection. The system administrator sets the number with the environment variable `MOLGENIS_CUBE_MAX_CONCURRENT`. A cube that arrives when the server is busy waits in line, first come first served, for at most its time limit. Once it runs, it gets its full time limit. A cube that waited its whole limit is refused with an error that gives the number. Try again later.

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
