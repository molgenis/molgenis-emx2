# System administrator

## Server settings

### Demo dataset

#### key

`MOLGENIS_INCLUDE_CATALOGUE_DEMO`

#### description

Boolean defining whether to load the demo catalogue on server startup

#### default

`false`

## Schema settings

### App logo

#### key

`CATALOGUE_LOGO_SRC`

#### description

String containing [URL](https://developer.mozilla.org/en-US/docs/Web/HTML/Reference/Elements/img#src) of the logo image

#### default

None, if set the env logo is shown else the molgenis logo is shown

### Notification

#### key

`CATALOGUE_BANNER_HTML`

#### description

String containing html to be rendered in page banner

#### default

None, no notification message is shown

### Catalogue landing page title

#### key

`CATALOGUE_LANDING_TITLE`

#### description

Main title shown on landing page

#### default

"Browse all catalogue contents"

### Landing page description

#### key

`CATALOGUE_LANDING_DESCRIPTION`

#### description

Description text or subtitle shown on landing page

#### default

"Select one of the content categories listed below."

### Landing page call-to-action (CTA) labels

#### keys

`CATALOGUE_LANDING_COHORTS_CTA`

`CATALOGUE_LANDING_NETWORKS_CTA`

`CATALOGUE_LANDING_VARIABLES_CTA`

#### description

The label shown on landing CTA element for each of the main sections

#### default

"Cohorts", "Networks", "Variables"

### Landing page call-to-action (CTA) descriptions

#### keys

`CATALOGUE_LANDING_COHORTS_TEXT`

`CATALOGUE_LANDING_NETWORKS_TEXT`

`CATALOGUE_LANDING_VARIABLES_TEXT`

#### description

The descriptive text shown underneath each CTA element

#### default

- `CATALOGUE_LANDING_COHORTS_TEXT`: "A complete overview of all cohorts and biobanks."
- `CATALOGUE_LANDING_NETWORKS_TEXT`: "Collaborations of multiple institutions and/or cohorts with a common objective."
- `CATALOGUE_LANDING_VARIABLES_TEXT`: "A complete overview of available variables."

### Landing page information cards

#### keys

`CATALOGUE_LANDING_PARTICIPANTS_LABEL`

`CATALOGUE_LANDING_PARTICIPANTS_TEXT`

`CATALOGUE_LANDING_SAMPLES_LABEL`

`CATALOGUE_LANDING_SAMPLES_TEXT`

`CATALOGUE_LANDING_DESIGN_LABEL`

`CATALOGUE_LANDING_DESIGN_TEXT`

`CATALOGUE_LANDING_SUBCOHORTS_LABEL`

`CATALOGUE_LANDING_SUBCOHORTS_TEXT`

#### description

Labels and descriptive texts for the information cards on the landing page

#### default

- `CATALOGUE_LANDING_PARTICIPANTS_LABEL`: "Participants"
- `CATALOGUE_LANDING_PARTICIPANTS_TEXT`: "The cumulative number of participants of all datasets combined."
- `CATALOGUE_LANDING_SAMPLES_LABEL`: "Samples"
- `CATALOGUE_LANDING_SAMPLES_TEXT`: "The cumulative number of participants with samples collected of all datasets combined."
- `CATALOGUE_LANDING_DESIGN_LABEL`: "Longitudinal"
- `CATALOGUE_LANDING_DESIGN_TEXT`: "Percentage of longitudinal datasets. The remaining datasets are cross-sectional"
- `CATALOGUE_LANDING_SUBCOHORTS_LABEL`: "Subcohorts"
- `CATALOGUE_LANDING_SUBCOHORTS_TEXT`: "The total number of subcohorts included"

### All data page additional html content

#### key

`CATALOGUE_ALL_ADDITIONAL_HTML`

#### description

String containing html to be rendered on the all ( default subcatalogue) page

(note: its up to the user to ensure the html is well formatted, styled and responsive)

#### default

None, no additional content is shown

### Catalogue store

#### key

`CATALOGUE_STORE_IS_ENABLED`

#### description

Boolean which enables the catalogue store, if enabled, `CATALOGUE_STORE_URL` and `CATALOGUE_STORE_VERSION` also need to be set.

#### default

None, the catalogue data store is disabled.

#### key

`CATALOGUE_STORE_URL`

#### description

String containing the url to the external data provider with which the store communicates.

#### default

None, not used if the store is disabled

#### key

`CATALOGUE_STORE_VERSION`

#### description

String containing the api version of the external data provider.
Currently supported versions:

- `negotiatorV3` (BBMRI Negotiator)

#### default

None, not used if the store is disabled

### Paper extracting  (Alpha)

Paper extracting lets users (given sufficient permission) upload a research paper as a PDF in the catalogue and download an Excel workbook with the cohort metadata extracted from it.

The feature consists of three parts:

- The catalogue app, which stores each uploaded paper as a row in a `Jobs` table and shows the status and result of the job.
- The [emx2-hpc-bridge](https://github.com/molgenis/emx2-hpc-bridge), which runs on a high performance computing (HPC) cluster. It polls the `Jobs` table, starts the extraction and uploads the result. Only the cluster connects to the EMX2 server, the server never needs to reach the cluster.
- The [paper-extracting](https://github.com/molgenis/paper-extracting) pipeline, which the bridge starts as a Slurm job to extract the metadata from the paper.

#### keys

`CATALOGUE_ENABLE_PAPER_EXTRACTING`

`CATALOGUE_PAPER_EXTRACTING_SCHEMA`

#### description

Set both keys in the settings of the catalogue schema.

- `CATALOGUE_ENABLE_PAPER_EXTRACTING`: Boolean which enables paper extracting when set to `true`.
- `CATALOGUE_PAPER_EXTRACTING_SCHEMA`: String containing the name of the schema that holds the `Jobs` table. This is the same schema as the `EMX2_SCHEMA` setting of the bridge.

#### default

None, paper extracting is disabled. Paper extracting is only enabled when both keys are set. If it is disabled, the "Import data from papers" menu item is hidden and the `/paper-extracting` page redirects to the landing page.

#### setup

Follow the [setup description of the emx2-hpc-bridge](https://github.com/molgenis/emx2-hpc-bridge#setup) to set up the bridge and the schema that holds the jobs. Then set the keys above to enable the feature in the catalogue.

Only users with a role starting with `Submit_` ( and admin users) can submit papers and see there own jobs.

The bridge runs one extraction at a time, further jobs wait until the cluster is free.

## Theme Configuration

You can configure the application theme either **at deploy time** or **at runtime**.

- 🏗️ Deploy Time: Set the NUXT_PUBLIC_EMX2_THEME environment variable to the theme value.
- ⚙️ Run Time: Create or update the CATALOGUE_THEME settings to the theme value.

If neither value is provided, the default theme **molgenis** will be used.

#### debug theme

For debugging or development purposes, you can override the active theme by adding a query parameter to the URL:, `?theme=my-theme`

## Favicon

A themed favicon is set by placing a [theme].ico file in the public/img folder.
At runtime the [theme] is replaced by the value as set in the `NUXT_PUBLIC_EMX2_THEME` environment setting.
If no theme is set, the default MOLGENIS favicon is shown.

## Analytics

Analytics can be enabled by setting the following environment variables:

`NUXT_PUBLIC_ANALYTICS_KEY`: The analytics measurement id.

`NUXT_PUBLIC_ANALYTICS_PROVIDER`: The analytics provider. Either `site-improve` for [Siteimprove](https://www.siteimprove.com/)
or `google-analytics` for [Google Analytics](https://marketingplatform.google.com/about/analytics/).

`NUXT_PUBLIC_ANALYTICS_DOMAIN`: optional analytics domain as used by some providers.

## Private catalogue

Use a private catalogue when the catalogue data may only be seen by signed in users.

#### key

`NUXT_PUBLIC_PRIVATE_CATALOGUE`

#### description

Boolean that runs the catalogue as a private catalogue. This setting is for the catalogue (Nuxt) server, not for the MOLGENIS server. It is read when the catalogue server starts, so the same catalogue image can run as a public or as a private catalogue.

#### default

`false`, the catalogue is public and its pages are rendered on the server.

### What changes in a private catalogue

- Pages are rendered in the browser only. The catalogue server sends the app, and the browser fetches the data from the MOLGENIS server with the session of the user. The data never passes through the catalogue server, and is not cached there.
- Pages are sent with `Cache-Control: private, no-store`, so shared caches, such as a proxy or a CDN, do not keep them.
- Visitors who are not signed in only see a welcome page (`/welcome`) and the sign in page (`/login`). Any other page sends them to the welcome page. After they sign in, they return to the page they asked for.
- Signed in users see an account menu in the header. When they sign out, they return to the welcome page.
- If OIDC is enabled on the MOLGENIS server, the sign in page sends users to the OIDC provider. Otherwise users sign in with their MOLGENIS username and password.

### The setting does not protect the data

The setting only changes where pages are rendered and which pages visitors see when they are not signed in. Who can see the data is still decided by the [permissions](../molgenis/use_permissions.md) of the catalogue schemas on the MOLGENIS server. For a private catalogue:

- Make sure the user `anonymous` has no role in the catalogue schema, or in other schemas that the catalogue shows, such as staging areas and `CatalogueOntologies` if those must also be private.
- Give the users who may see the catalogue a role in these schemas, for example `Viewer`.

If `anonymous` can still view a schema, anyone can request that data directly from the MOLGENIS API, also when the catalogue shows them the welcome page.

### How to set it

With docker, set the environment variable on the catalogue container:

```
NUXT_PUBLIC_PRIVATE_CATALOGUE=true
```

With the [helm chart](../molgenis/run_helm.md), set `ssrCatalogue.environment.privateCatalogue` to `true`, for example:

```
helm upgrade --install my-molgenis ./helm-chart --set ssrCatalogue.environment.privateCatalogue=true
```

Restart the catalogue server after you change the setting.

### Sign in with OIDC on a separate catalogue host

When the catalogue runs on its own host, for example `catalogue.example.org` next to `emx2.example.org`, users must sign in on the catalogue host, as the session cookie belongs to that host. For OIDC:

- Set `MOLGENIS_OIDC_CALLBACK_URL` to a comma separated list with one url per host, see [Sign-in using Open ID Connect (OIDC)](../molgenis/use_permissions.md#sign-in-using-open-id-connect-oidc).
- Add `https://[catalogue host]/_callback` as an allowed redirect url in the OIDC provider.
- Make sure the reverse proxy sends `/_login` and `/_callback` on the catalogue host to the MOLGENIS server. The helm chart does this for you.

## Data model changelog

Below is a list of versions of the data model with a description of changes made for each version.
Note that the list only goes back to the most recent breaking change, i.e. the most recent major version update.

| Version | Changes                                                                                                                                                                                                                                                                                                                                                                                                |
| ------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| 5.0     | Breaking change from version 4.x due to renaming _Collections_ to _Resources_.                                                                                                                                                                                                                                                                                                                         |
| 5.1     | Made 'type' a required property for _Resources_.                                                                                                                                                                                                                                                                                                                                                       |
| 5.2     | Introduced table _Internal identifiers_. Added exclusion criteria to _Resources_.                                                                                                                                                                                                                                                                                                                      |
| 5.3     | Added clarification on use of keywords.                                                                                                                                                                                                                                                                                                                                                                |
| 5.4     | Added UMCU and INTEGRATE cohorts profiles.                                                                                                                                                                                                                                                                                                                                                             |
| 5.4.x   | Added data items for valid DCAT HRICore 1.0: contact point, publisher, theme, creator, issued, modified.                                                                                                                                                                                                                                                                                               |
| 5.4.x   | Added tables for Fair Data Point: Container, Endpoint, Agent.                                                                                                                                                                                                                                                                                                                                          |
| 5.5     | Fixed reflinks, typos and added demo data to fit DCAT HRICore 1.0.                                                                                                                                                                                                                                                                                                                                     |
| 5.6     | Removed computed value for Catalogues.description. Added missing demo data descriptions.                                                                                                                                                                                                                                                                                                               |
| 6.0     | Breaking change. We merged 'Catalogues' into 'Resources'. To solve download from old, import in new and then in Resourcs.types set 'catalogue' to those records previously linked in Catalogues'                                                                                                                                                                                                       |
| 6.0.1   | Add Resources.publications and Resources.information to INTEGRATE profile. To update reload updated molgenis.csv to INTEGRATE cohorts staging areas or add columns in schema editor.                                                                                                                                                                                                                   |
| 6.0.2   | Add Resources.catalogue types to NetworksStaging profile. To update reload updated molgenis.csv to Network staging areas or add column in schema editor                                                                                                                                                                                                                                                |
| 6.0.3   | Delete visible expression=FALSE from Contacts.display name. To update reload updated molgenis.csv to catalogue schema or update in schema editor                                                                                                                                                                                                                                                       |
| 6.0.4   | Removed staging area profiles from rdf properties in Resources table. To update reload updated molgenis.csv and data to staging schemas or update in schema editor                                                                                                                                                                                                                                     |
| 7.0.0   | Breaking change. Changes to strcuture of tables and addition and deletion of attributes to make data model compatible with HRICore2.x. See [diff](https://github.com/molgenis/molgenis-emx2/raw/master/docs/resources/datamodel_6_to_7_diff.xlsx) for the exact changes. To update run migrations, see [README](https://github.com/molgenis/molgenis-emx2/raw/master/data/scripts/catalogue/README.md) |
| 7.0.1   | Delete items that are not in healthdcat or hricore for dcat:catalogue from network staging profile. To update reload updated molgenis.csv to staging schemas or update in schema editor                                                                                                                                                                                                                |
| 7.0.2   | Add Organisations.department to UMCUCohorts profile. To update reload updated molgenis.csv to staging schemas or update in schema editor                                                                                                                                                                                                                                                               |
| 7.1.0   | Add Resources.continents columnType ontology_array. To update reload updated molgenis.csv to catalogue and staging schemas or update in schema editor and load Continents.csv to CatalogueOntologies                                                                                                                                                                                                   |
| 7.1.1   | Delete profiles for catalogue and catalogue staging templates from attributes that refer to MedDRA ontology. To update reload updated molgenis.csv and data to catalogue and staging schemas                                                                                                                                                                                                           |
| 7.1.2   | Change columnType for some attributes from int to non_negative_int to produce correct rdf export. To update reload updated molgenis.csv to catalogue and staging schemas or update in schema editor                                                                                                                                                                                                    |
| 7.2.0   | Add Variables.generated_keywords for DataCatalogueFlat profile only. To update reload updated molgenis.csv to catalogue schema or update in schema editor                                                                                                                                                                                                                                              |
| 7.3.0   | Adapt resource types in CatalogueOntologies and delete 'Resources.other type'. This affects the catalogue app as well. To update run migrations run_7.3.py, see [README](https://github.com/molgenis/molgenis-emx2/raw/master/data/scripts/catalogue/README.md)                                                                                                                                        |
| 7.3.1   | Remove dcat:Dataset annotation and hricore conditional required items in Subpopulations and Collection events tables. To update reload updated molgenis.csv to catalogue schema                                                                                                                                                                                                                        |
| 7.4.0   | Add 'Resources.main catalogue' boolean. When 'True' this setting will take the logo, description and title from the Resource stable to display on the global landing page. To update reload updated molgenis.csv to catalogue and network staging schemas or update in schema editor.                                                                                                                  |
| 8.0.0   | Split Resources into subtables Networks, Catalogues and Collections with proper class semantics per subtable. This affects the catalogue app as well. To update run migrations run_8.0.py, see [README](https://github.com/molgenis/molgenis-emx2/raw/master/data/scripts/catalogue/README.md)                                                                                                         |
| 8.0.1   | Fix Resource counts table for profile CohortsStaging. To update reload updated molgenis.csv to staging schemas with CohortsStaging profile.                                                                                                                                                                                                                                                            |
| 8.1.0   | Add 'Variables.original language description'. To update reload updated molgenis.csv to schemas.                                                                                                                                                                                                                                                            |
| 8.2.0   | Add 'Variables.ontology term URI' and change 'Variable value.ontology term URI' to columnType hyperlink. To update reload updated molgenis.csv to schemas.                                                                                                                                                                                                                                                            |
| 9.0.0   | Change Datasets to Tables. To update run migrations run_9.0.py, see [README](https://github.com/molgenis/molgenis-emx2/raw/master/data/scripts/catalogue/README).                                                                                                                                                        |
| 9.1.0   | Add 'Variable value mappings' table. To update reload updated molgenis.csv to catalogue and staging schemas or update in schema editor                                                                                                                                                         |
| 9.2.0   | Edits to data model for hricore v2.1.0 compatbility. Add Provenance table and changes to semantics. Variables.format to enum. To update reload updated molgenis.csv to catalogue and staging schemas or update in schema editor                                                                                                                                                         |
| 9.3.0   | Delete 'Contacts.statement of consent personal data', add a disclaimer note. To update download staging areas with UMCGCohortsStaging profile and reupload with updated molgenis.csv                                                                                                                                                         |
| 9.4.0   | Add imaging metadata attributes and ontology look-ups. To update reload updated molgenis.csv to catalogue and staging schemas.                                                                                                                                                         |
| 9.5.0   | Add 'Catalogues.homepage'. When set, the catalogue landing page links to this page instead of to the catalogue on this server. To update reload updated molgenis.csv to catalogue and network staging schemas or update in schema editor.                                              |
| 10.0.0   | Merge of BBMRI directory model into catalogue model. To update run migrations with run.py and update_10_0.py, see [README](https://github.com/molgenis/molgenis-emx2/raw/master/data/scripts/catalogue/README).                                                                                                                                                        |
| 10.1.0   | Add Tools table as extension of Resources. To update upload molgenis.csv to catalogue and staging schemas                                          |
| 10.2.0   | Add 'display' to columns, which sets how record pages show them: the title, a detail or nested tables, cards, links or bullets. Record pages no longer show 'keywords', 'publisher', 'creator' and 'contact point' of a resource; the table and the edit form still do. To update upload molgenis.csv to catalogue and staging schemas.                                          |
