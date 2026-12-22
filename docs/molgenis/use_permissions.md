# Permissions

## Standard roles

Currently we have as standard roles:

* **manager** - context: schema. Has permissions to assign roles to users in its schema. Can create/change/remove tables and
  columns (i.e. change the schema)
* **editor** - context: schema. Has permission to insert, update, delete rows in tables. Can NOT change schema.
* **viewer** - context: schema. Has permission to view data.
* **aggregator** - context: schema. Has permission to count table rows (unless <10), and to view ontology data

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
offers a row query (`Pet`), an aggregate query (`Pet_agg`) and a grouped aggregate query
(`Pet_groupBy`). Which of these you can use depends on your role:

| Query | Member | Exists | Range | Aggregator | Count | Viewer and up |
|-------|--------|--------|-------|------------|-------|---------------|
| Retrieve rows: `Pet { name }` | – | – | – | – | – | ✓ |
| `Pet_agg { exists }` | – | ✓ | ✓ | ✓ | ✓ | ✓ |
| `Pet_agg { count }` | – | – | rounded up to 10, 20, 30, … | exact, but at least 10 | exact | exact |
| `Pet_agg { min, max, avg, sum }` | – | – | – | – | – | ✓ |
| `Pet_groupBy { count }` | – | – | – | – | exact | exact |
| `Pet_groupBy { sum }` | – | – | – | – | - | ✓ |
| Group by an ontology column: `Pet_groupBy { count, tags { name } }` | – | – | – | – | ✓ | ✓ |
| Group by any other column: `Pet_groupBy { count, category { name } }` | – | – | – | – | – | ✓ |
| `filter` and `search` arguments on the queries above | – | ✓ | ✓ | ✓ | ✓ | ✓ |
| Retrieve rows from ontology tables: `Tag { name }` | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |

The same number of matching rows is reported differently per role in `Pet_agg { count }`:

| Actual number of rows | Range | Aggregator | Count, Viewer and up |
|-----------------------|-------|------------|----------------------|
| 0 | 0 | 10 | 0 |
| 3 | 10 | 10 | 3 |
| 10 | 10 | 10 | 10 |
| 14 | 20 | 14 | 14 |
| 27 | 30 | 27 | 27 |

Notes:

* A query field that your role does not allow is left out of the GraphQL schema, so asking for it
  returns a validation error rather than an empty result.
* A custom role that has been granted **select** on a table gets the same access as **viewer** on
  that table, limited to the rows it may see when [row-level security](#row-level-security) is
  enabled. Without **select** on a table, a custom role cannot query that table at all.
* Ontology tables can be read by every role, including **member**.

## What each role can do with a cube

A [cube](dev_graphql.md#cube-count-rows-per-group) (`Pet_cube`) counts rows per group, also through linked tables. Its rules differ from those of `Pet_agg` and `Pet_groupBy`.

**Row-level security applies:** a cube counts only the rows you may see. In a list, a record does not count either when the cube groups by a required link of that record and you may not see the linked row.

**The whole cube answers at one role.** That role is your lowest role among every table the query touches: the root, and every table on the path to a column it selects, filters on or orders by. With Viewer on Visits and Aggregator on Clinics, a cube that groups visits by a column of Clinics answers as for Aggregator. A table where you have less than Exists is not in the cube type, so no query reaches it.

**A lookup does not lower that role.** A lookup is a table you can view on every row, that the cube reaches through a ref or ref_array, and that is not the root or a table reached through a refback. Ontology tables are lookups for every schema user. A lookup offers its key, labels and other columns at every role. It stops being a lookup in a query that also uses a table below it that is no lookup.

| What the query uses | Exists | Range | Aggregator | Count | Viewer |
|---|---|---|---|---|---|
| `_exists` | ✓ | ✓ | ✓ | ✓ | ✓ |
| `_range { from to }` | – | steps of 10: 10 to 19, 20 to 29, … | ✓ | ✓ | ✓ |
| `_count` | – | – | null under 10 | exact | exact |
| `_sum`, `_avg` | – | – | null under 10 values, not of a binned or key column | exact, not of a binned or key column | exact |
| `orderby` on `_count` | – | – | – | ✓ | ✓ |
| Group by an enum, boolean, bin, or a column of a lookup | ✓ | ✓ | ✓ | ✓ | ✓ |
| Group by a key, label or string of a table that is no lookup | – | – | – | – | ✓ |
| The root's key reached again through a link, or the key of a row reached through a refback | – | – | – | – | ✓ |
| A group with fewer than 10 roots | left out | left out | left out | shown | shown |
| A measure on a linked table over fewer than 10 of its rows, 0 included | null | null | null | exact | exact |
| `search`, and the search operators in a filter | – | – | – | – | ✓ |

At the root itself, only an enum, a boolean, a link, a bin or the year of a date can be a dimension, at every role.

The same group is reported differently per role:

| Roots in the group | Exists: `_exists` | Range: `_range` | Aggregator: `_count` | Count and Viewer: `_count` |
|---|---|---|---|---|
| 3 | left out | left out | left out | 3 |
| 10 | true | 10 to 19 | 10 | 10 |
| 14 | true | 10 to 19 | 14 | 14 |
| 27 | true | 20 to 29 | 27 | 27 |

A cube lists only groups that occur in the data. So below Count, a cube without dimensions answers `[]` for 1 to 9 roots.

**Filters below Viewer take a fixed list of operators.** Every other operator is refused, also an operator added in a later release.

| Column kind | Operators |
|---|---|
| enum, boolean, and their arrays | `equals`, `not_equals`, `is_null`, `match_any`, `match_all` |
| link to a lookup | `equals`, `not_equals`, `is_null`, `match_any`, `match_all`; to an ontology also `match_any_including_children`, `match_any_including_parents`, `match_path` |
| a column of a lookup | any |
| link to another table | `is_null` |
| binned number or date | `between`, `not_between` on bin boundaries, `is_null`. A date without `cubeBins` takes year boundaries |
| any other column | none |

On a link, write these operators with a leading underscore, such as `_is_null` and `_match_any_including_children`.

Below Viewer, `between` on a binned column runs from one bin boundary up to, but not including, the next, and an end may be left open. At Viewer, `between` includes both ends, as in the row query. So the same filter can give a different count at Viewer. A filter on a binned column takes bin boundaries only, so it reveals no more than the bins do.

**Two differences from `_agg` are deliberate.** For a count under 10, Aggregator gets null from a cube and at least 10 from `_agg`. Aggregator and Count get sums and averages from a cube, which `_agg` keeps for Viewer.

**Known leaks, accepted.** The rule of 10 stops a casual reader, not a determined one:

- A total minus the visible groups can reveal the size of a group that was left out.
- Two cubes that differ in one filter can reveal a count that one of them hides.
- A table you can view, that each root links to one to one, stands in for the root's key: a filter on its key can single out one root at Count.
- A lookup can hold the subject itself. With Viewer on Animals and Aggregator on Visits, `Visits_cube { animal { id } }` answers visits per animal, and two cubes that differ in one animal show a fact of that animal.

The floor counts roots, so the root must be the subject you protect. A deployment that protects animals asks from `Animals_cube`, or gives no Viewer on Animals.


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
  user (i.e, make anonymous member of your schema)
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
