# Permissions

## Standard roles

Currently we have as standard roles:

* **manager** - context: schema. Has permissions to assign roles to users in its schema. Can create/change/remove tables and
  columns (i.e. change the schema)
* **editor** - context: schema. Has permission to insert, update, delete rows in tables. Can NOT change schema.
* **viewer** - context: schema. Has permission to view data.
* **aggregator** - context: schema. Has permission to count table rows, rounded up to 10, 20, 30, …, and to view ontology data

In addition we have special roles to allow for specific permissions around aggregation which currently only have effect on graphql and beacon APIs"

* **count** - context: schema. Has permission to count table rows, and to view ontology data
* **range** - context: schema: Has permission to count table rows, with a step-size of 10 (e.g. 10,20..120,130 etc.), and to view ontology data
* **exists** - context: schema: Has permission to see if data exists given certain filters, and to view ontology data

Finally there is one role that carries no permission on data at all:

* **member** - context: schema. Marks membership of a schema: the schema is visible in the schema list
  and can be used. Every other role, standard or custom, is a member of this role. Unlike **exists**
  it does not bypass row-level security, so a user who only reaches a table through **member** sees
  aggregates over the rows they are allowed to see, and nothing more.

## What each role can query in GraphQL

Roles inherit from each other in this order: **member** < **exists** < **range** < **aggregator** <
**count** < **viewer** < **editor** < **manager** < **owner**. Each role can do everything the roles
before it can. For every table the [GraphQL API](dev_graphql.md#table-query-and-mutation-functions)
offers a row query (`Pet`), an aggregate query (`Pet_agg`), a grouped aggregate query
(`Pet_groupBy`), a [cube](dev_graphql.md#cube-count-rows-per-group) (`Pet_cube`) and the [options of a filter](dev_graphql.md#facet-the-options-of-a-filter) (`Pet_facet`). Which of these you can use depends on your role:

| Query | Member | Exists | Range | Aggregator | Count | Viewer and up |
|-------|--------|--------|-------|------------|-------|---------------|
| Retrieve rows: `Pet { name }` | – | – | – | – | – | ✓ |
| Show, filter or search the key of a link in a query for rows, or show it in a download: `Pet { category { name } }` | – | – | – | – | – | with **viewer** on the linked table |
| `Pet_agg { exists }` | – | ✓ | ✓ | ✓ | ✓ | ✓ |
| `Pet_agg { count }` | – | – | rounded up to 10, 20, 30, … | rounded up to 10, 20, 30, … | exact | exact |
| `Pet_agg { min, max, avg, sum }` | – | – | – | – | – | ✓ |
| `Pet_groupBy { count }` | – | – | – | – | exact | exact |
| `Pet_groupBy { sum }` | – | – | – | – | - | ✓ |
| Group by an ontology column: `Pet_groupBy { count, tags { name } }` | – | – | – | – | ✓ | ✓ |
| Group by any other column: `Pet_groupBy { count, category { name } }` | – | – | – | – | – | ✓ |
| `Pet_cube { _exists }` | – | ✓ | ✓ | ✓ | ✓ | ✓ |
| `Pet_cube { _count, _range }` | – | – | rounded up to 10, 20, 30, … | rounded up to 10, 20, 30, … | exact | exact |
| `Pet_cube { _min, _max, _avg, _sum }` | – | – | – | – | – | ✓ |
| Group a cube by an enum, a boolean or a column with `groupBreaks`: `Order_cube { _exists, complete }` | – | ✓ | ✓ | ✓ | ✓ | ✓ |
| Group a cube by a text, key or label of a linked table: `Pet_cube { _exists, category { name } }` | – | with **viewer** on the linked table | with **viewer** on the linked table | with **viewer** on the linked table | with **viewer** on the linked table | with **viewer** on the linked table |
| Group a cube by any other column, such as a number without `groupBreaks`, or a date per year | – | – | – | – | – | ✓ |
| `Pet_facet { name }` on an ontology, an enum, a boolean or a column with `groupBreaks` | – | ✓ | ✓ | ✓ | ✓ | ✓ |
| `Pet_facet { name }` on a ref, ref array or refback | – | with **viewer** on the linked table | with **viewer** on the linked table | with **viewer** on the linked table | with **viewer** on the linked table | with **viewer** on the linked table |
| `Pet_facet { name }` on a date without `groupBreaks` | – | – | – | – | – | ✓ |
| `Pet_facet { count }` | – | – | rounded up to 10, 20, 30, … | rounded up to 10, 20, 30, … | exact | exact |
| `filter` and `search` arguments on `Pet_agg` and `Pet_groupBy` | – | ✓ | ✓ | ✓ | ✓ | ✓ |
| `filter` on `Pet_cube` by an enum or boolean column | – | ✓ | ✓ | ✓ | ✓ | ✓ |
| `filter` on `Pet_cube` by the key of a link | – | with **viewer** on the linked table | with **viewer** on the linked table | with **viewer** on the linked table | with **viewer** on the linked table | with **viewer** on the linked table |
| `filter` on `Pet_cube` with `in_bin`, with ends at the `groupBreaks` of the column | – | ✓ | ✓ | ✓ | ✓ | ✓ |
| `filter` on `Pet_cube` by any other column, or with another filter on a number, date or period | – | – | – | – | – | ✓ |
| `search` argument, or `_search` in a filter, on `Pet_cube` | – | – | – | – | – | ✓ |
| Retrieve rows from ontology tables: `Tag { name }` | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |

The same number of matching rows is reported differently per role in `Pet_agg { count }`:

| Actual number of rows | Range | Aggregator | Count, Viewer and up |
|-----------------------|-------|------------|----------------------|
| 0 | 0 | 0 | 0 |
| 3 | 10 | 10 | 3 |
| 10 | 10 | 10 | 10 |
| 14 | 20 | 20 | 14 |
| 27 | 30 | 30 | 27 |

Notes:

* A query field that your role does not allow is left out of the GraphQL schema, so asking for it
  returns a validation error rather than an empty result.
* A custom role that has been granted **select** on a table gets the same access as **viewer** on
  that table, limited to the rows it may see when [row-level security](#row-level-security) is
  enabled. Without **select** on a table, a custom role cannot query that table at all.
* Every role in a schema, including **member**, has **viewer** on its ontology tables. The rules for links are the same for an ontology as
  for any other table.
* A link, which is a ref, ref_array, refback or ontology column, shows the key of the row it points to. So you see a link only with **viewer** on the table it
  points to, and on each table in the key of that table. Your role in the schema of each table counts. With **viewer** on `Variant` and
  **count** on `Individual`, you see the variants, and not which individual has one:
  * A query for rows and a download leave out the link. A query in Java that names it, and a filter on it, give an error.
  * A text search does not look at the hidden key. It still searches the other columns, but it is slower than for a user who sees all links.
  * RDF leaves out the link. It leaves out the whole table when the hidden link is in the key of that table, because the address of a row holds its key.
  * A cube can still follow the link, as the rules below say. So you can count individuals with a variant in a region.
* In a cube, **range** and **aggregator** have the same rights as **count**. The only difference is that they see each
  `_count` rounded up to tens. A small group then cannot be found by subtracting the other groups from an exact total.
  `orderby` sorts by the number that the user sees.
* `Pet_facet` follows the rules of a cube with one `_by`, for its paths, its `filter` and its `search`.
* In a cube, **exists** groups and filters as **count** does. It sees which groups exist, and no count.
* A cube checks each table on its own, with your role in the schema of that table. The rules are the same for the
  table you count and for a linked table. With a role from **exists** to **count** on a table you can follow its links, group by its enums, booleans
  and columns with `groupBreaks`, and filter on its enums and booleans, and with `in_bin` on its columns with `groupBreaks`. Any other column, such as a label, a number, a date per year, or a text in a filter, needs
  **viewer** on its own table. The tables on the path to it do not. For example, with **count** on `Order` and `Pet` and
  **viewer** on `Category`, you can count orders per name of the category of their pet.
* `in_bin` below **viewer** takes only ends that are `groupBreaks` of the column, or an open end. With the breaks 18 and 65, `["18,65"]` and
  `["65,"]` work. `["18,30"]` gives an error that names the breaks, and `between` does too.
  With `5 years` on a date, an end is 1 January of a year that you can divide by 5, such as `2000-01-01,2010-01-01`.
* The `breaks` that a query gives to [`_by`](dev_graphql.md#a-dimension-as-a-path-_by) follow the same rule: below **viewer**, each break must be one of the
  `groupBreaks` of the column. So you can merge the bins of the model, and you cannot split them.
* A dimension with `_by` needs the same roles as the same column in the nested selection. With several paths, that holds for each path.
  The `filter` of a path follows the rules for a filter through a link, and the weakest role on any path decides how you see the count.
* A column that a table inherits also needs your role on the table that stores it. Such a label, number or date, or a text in a filter, needs **viewer** on both tables,
  because it shows which rows are in the table that inherits.
* The weakest role decides how you see a count. It looks at the table that is counted, the path to it, and each table that a
  group or a filter uses. If you have **aggregator** or **range** on one of them, the count is rounded up to tens. If you have **exists**
  on one of them, the cube refuses the count and names the table.
* A sum, an average, a minimum or a maximum needs **viewer** on its own table and on each linked table on the path to it. It
  also needs **count** on the table you count and on each linked table that a group or a filter uses, because an exact sum per group can give away a rounded count.
* A filter in a cube on a column of the table you count follows the rules above: below **viewer** it takes only enums, booleans and the bins of `groupBreaks`. A text search
  needs **viewer** on the table it searches.
* A filter through a link, such as `orders: { complete: { equals: true } }`, follows your role on the linked table:
  * A query for rows needs **viewer** on the linked table.
  * A cube needs at least **exists** on it. With a role from **exists** to **count**, it takes a filter on its enums, booleans and the bins of `groupBreaks`. Any other column, its key
    and a text search need **viewer** there. `_is_null`, such as "has an order", needs only the role from **exists** up.
  * `_agg` and `_groupBy` need at least **exists** on the linked table.
* A filter that your role does not allow returns an error. Beacon skips a schema that refuses the filter.
* With **range** or **aggregator** you see counts rounded up to tens, but zero stays 0. With a filter that selects one row, a
  count of 0 or 10 tells whether that row matches, and so does `_exists`. Do not give a role from **exists** to **count** on
  small tables with data that must stay private.

## Custom roles

In addition to the standard schema-wide roles above, **Manager** and **Owner** users can create
custom roles with fine-grained, per-table access control. A custom role can hold any combination of:

| Privilege | What it allows |
|-----------|----------------|
| **select** | Read rows from the table |
| **insert** | Insert new rows |
| **update** | Update existing rows |
| **delete** | Delete rows |

Custom roles are independent of each other and of the standard roles. A user assigned a custom role
does not automatically inherit Viewer, Editor, or any other standard role — they can only access the
specific tables that have been explicitly granted to their role.

Custom roles can be created, updated, and deleted through the [GraphQL API](dev_graphql.md#table-level-permissions-api).
Admins can list the custom roles of all schemas, with their permissions and users, through
`_admin { customRoles }` on the root API.

## Row-level security

Custom roles support **row-level security (RLS)**, which restricts which rows a user can see within a
table — not just whether they can access the table at all.

When RLS is enabled for a role on a table:

1. A `mg_roles` column (a string array) is added to the table.
2. Each row is tagged with exactly one role name that owns it, e.g. `mg_roles: ["TeamA"]`.
3. A user with only an RLS role can see, update, or delete rows where their role appears in `mg_roles`.
4. Rows with an empty `mg_roles` are **not** visible to users who only hold an RLS role — they are
   readable only by Viewer and up, and counted by the aggregate roles.

> **Current limitation:** `mg_roles` is stored as an array for future extensibility, but at present
> only **one role per row** is supported. Setting more than one value in `mg_roles` is not yet
> supported and the behaviour is undefined.

**Automatic row ownership:**

When a user whose only write access to a table comes from an RLS role inserts or saves a row without
providing `mg_roles` (or providing an empty one), the backend tags the row with that user's role. A
row would otherwise match no role and be rejected.

Users who are not restricted by RLS on that table (Editor, Manager, Owner, admin, or a plain
non-RLS grant) are unaffected: their rows stay untagged unless they set `mg_roles` themselves.
Updates never rewrite the `mg_roles` of an existing row.

**Who bypasses row-level security:**

RLS is bypassed in three cases:

- **Exists** and up: bypass for SELECT only. Because roles inherit, this one rule covers the
  aggregate roles **Exists**, **Range**, **Aggregator** and **Count** as well as **Viewer** and up.
  Aggregate roles are schema-wide, so their counts stay over the whole table when row-level security
  is enabled; they still cannot retrieve rows. **Viewer** and up do read all rows. A user can hold
  both an RLS role and Viewer at the same time — they then read all rows (including rows with an
  empty `mg_roles`) but their writes stay limited to rows tagged with their RLS role.
- **Editor**, **Manager**, or **Owner** role: bypass for all operations.
- A non-RLS custom role granted on the same table: bypass for all operations on that table.
  Granting RLS to one role does not restrict another role that has a plain (non-RLS) grant.

A custom role never bypasses row-level security by itself, not even for aggregates: it holds the
**Member** role rather than **Exists**, so its counts only cover the rows it may see.

**Example:**

| id | title | mg_roles | Who can see it |
|----|-------|----------|----------------|
| a1 | Team A only | `["TeamA"]` | Members of `TeamA`; schema Viewer/Editor/Manager/Owner |
| b1 | Team B only | `["TeamB"]` | Members of `TeamB`; schema Viewer/Editor/Manager/Owner |
| open | No role set | *(empty)* | Schema Viewer/Editor/Manager/Owner **only** |

- A user with **only** the `TeamA` role sees `a1` but not `b1` or `open`.
- A user with the `TeamA` role **and** the schema Viewer role sees all three rows (`a1`, `b1`, and
  `open`), because the Viewer role grants a bypass for reads. Their writes are still restricted to
  rows tagged `TeamA`.
- A user with **only** a schema Viewer role (no RLS role) also sees all rows.

RLS is automatically disabled on a table when the last role with row-level access is revoked. The
`mg_roles` column and any data in it are kept; only the row filter is removed.

## Permissions to change settings

Settings can be stored at schema level and at table level (see [database settings](use_database_settings.md)):

* **Schema settings** can be changed by users with the **manager** role (or higher).
* **Table settings** can be changed by anyone with update permission on that table. This includes the
  schema-wide **editor** role, but also a custom role that grants table-level **UPDATE** on that
  specific table — i.e. a user does not need the schema-wide editor role to change a table's settings
  if they have been granted update on that table directly.

The **admin** user can change any setting.

## Users can get roles in a schema

Access to databases is controlled by providing roles to users. A user with a role we call a 'member' of a
database/schema. See: [database settings](use_database_settings.md).

In addition there are three special users:
* **anonymous** - context: whole database. Is any user that has not signed in. You can give 'view' permission to 'anonymous'
  user (i.e, make anonymous member of your schema). Every signed-in user also has the rights that you give to 'anonymous'.
* **user** - context: whole database. Is any user that has signed in. E.g. you can give 'edit' permission to 'user' to say that all authenticated users are authorized to edit
* **admin** - context: whole database. Has rights to view and edit everything (cannot be changed).


## Users can be managed by admin

Individuals can 'sign up' to register themselves to MOLGENIS databases, choosing username and password. Special user is
the 'admin'. Only this user can see and create other users.

## Admin rights can be delegated
Root admin user can grant admin rights to other users. These users can perform administrative tasks across the system, similar to the root admin.

Details:
* Only the root admin can grant or revoke admin rights.
* A user with admin status has full access to manage schemas, users, and permissions across the system.
* Users with admin status cannot change the root admin's password or remove the root admin account.

# Sign-in using Open ID Connect (OIDC)

Users can be authenticated using an existing account via Open ID Connect (OIDC). To enable users to sign-in using OIDC,
the Molgenis instance must be configured to use OIDC. When OIDC is enabled, users are no longer presented with the
option to sign-up

When OIDC is enabled, the admin user can bypass the oidc login by using the admin
route (```[service-location]/apps/central/#/admin```)

## Enabling OIDC
MOLGENIS uses pac4j, see https://www.pac4j.org/docs/clients/openid-connect.html explaining some of the settings we expose.

### To enable OIDC the following environment variables need to be set:

```
MOLGENIS_OIDC_CLIENT_ID // the id for the molgenis instance as set in the authentication provider
MOLGENIS_OIDC_CLIENT_SECRET // the client secret as set in the authentication provider
MOLGENIS_OIDC_CLIENT_NAME // the client name as set in the  authentication provider, defaults to MolgenisAuth
MOLGENIS_OIDC_DISCOVERY_URI // location of authentication provider (with path to relevant service)
MOLGENIS_OIDC_CALLBACK_URL // public available endpoint for molgenis service to handle the login action ( https://[public server location]/_callback, note the '_callback' is added by the molgenis server )
```

When one MOLGENIS server is reached on more than one host, for example a separate host for the
catalogue, set `MOLGENIS_OIDC_CALLBACK_URL` to a comma separated list with one url per host:

```
MOLGENIS_OIDC_CALLBACK_URL="https://mymolgeniserver,https://catalogue.mymolgeniserver"
```

The sign in then returns to the host where it started. A request for a host that is not in the list
uses the first url. Each `https://[host]/_callback` must be an allowed redirect url in the
authentication provider, and the reverse proxy must send `/_login` and `/_callback` on each host to
the MOLGENIS server.

Optionally:
```
MOLGENIS_OIDC_UNSIGNED_TOKEN // boolean indicating if unsigned tokens can be used, i.e. the 'none' algorithm

```

#### note: if oidc was previously disabled 
- signin to the emx2 server as Admin
- go to the settings app ( .../apps/central/#/admin/settings)
- and change the ```isOidcEnabled``` setting from ```false``` to ```true``` 


### The OIDC provider must return a valid ```email``` field ( also known as claim ) as part of the oidc profile response.

If a user with the given email is already known in the emx system the the oidc user will be logged in as this user. If
the email is not know a new user is created in the emx system ( with email provided oidc profile ) and the user is
signed in.

### Disabling OIDC

Remove the ```MOLGENIS_OIDC_CLIENT_ID``` environment variable and restart the server

### FAQ: hints to setup Keycloak and providers such as Life Science AAI (LS-AAI)

We learnt the following settings helped to get all running properly:

* install a 'keycloakserver'
* within keycloak, create a realm, e.g. 'myrealm'.
* within the realm, under 'login' set email as username
* within the realm, under authentication in required actions check 'configure OTP'(=MFA) 'verify email' as 'Default
  action'
* within the realm, setup a client with 'clientID'='myclientid' and set Access Type = 'confidential'.
* This will add a 'credentials tab' for your client containing a 'Secret' you need below
* probably within this client you also want to set Base url (so in keycloak it is linked as application for user)

See environment variables below:

```
MOLGENIS_OIDC_CLIENT_ID="myclientid" 
MOLGENIS_OIDC_CLIENT_SECRET="Secret"
MOLGENIS_OIDC_DISCOVERY_URI="http://keycloakserver/realms/myrealm/.well-known/openid-configuration"
MOLGENIS_OIDC_CALLBACK_URL="https://mymolgeniserver"
```
