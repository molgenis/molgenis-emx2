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
- `<table>_facet` - ontology terms or referenced rows in use with their `count`, to build filter options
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

### facet query example

Use `<table>_facet` to show filter options with counts. It returns only the ontology terms that are in
use, together with their ancestors, or the referenced rows that are in use, in a single query. Options
with a count of 0 are left out.

```graphql
{
  tags: Pet_facet(path: ["tags"], filter: { category: { name: { equals: "cat" } } }) {
    name
    label
    definition
    parent
    count
  }
  orderedTags: Order_facet(path: ["pet.tags"]) {
    name
    count
  }
  pets: Order_facet(path: ["pet"]) {
    name
    count
  }
}
```

- `path` lists the ontology or reference columns to count. Use dots to follow references. With more than
  one path, a row counts once if any of the paths has the option. All paths must refer to the same
  ontology or table.
- For a reference, `name` is the key of the referenced row, and `label`, `definition` and `parent` are
  empty. The referenced table must have a key of one column. Refback columns can be followed with a dot,
  but not counted themselves.
- `count` is the number of rows of the table, not of the referenced table. A row also counts for all
  ancestors of its terms, as with the `_match_any_including_children` filter.
- The count of an option equals the count from `_agg` when you add that option to `filter` at `path`.
  Conditions nested in the same object therefore apply to the same referenced row. Wrap conditions in
  `_and` to keep them independent.
- To let users select more than one option, leave the selection of the facet itself out of `filter`.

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

Object-level filters apply logical or comparison operators to the object as a whole, rather than to individual fields. 
In this case, `not_equals` compares against the primary key (`name` for Pet).

```graphql
{
  Pet (filter: { not_equals: { name: "pooky" } }) {
    name
  }
}
```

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
