# Beacon v2

The Beacon Project is developed under a Global Alliance for Genomics and Health ([GA4GH](https://www.ga4gh.org/))
Initiative for the federated discovery of genomic and phenoclinic data in biomedical research and clinical applications
by aggregating worldwide genomics dataset under one umbrella.
The version 2 (v2) of the Beacon protocol has been accepted as GA4GH standard in Spring 2022.
Beacon project home page can be found [here](https://beacon-project.io/) and the source
code [here](https://github.com/ga4gh-beacon/beacon-v2/).
Beacon v2 is available as an API in MOLGENIS EMX2.

Loading a database with a beacon profile will make the Beacon API available, coming in two flavours:

- [Beacon V2 specification](https://github.com/ga4gh-beacon/beacon-v2/) served at `<server>/<database>/api/beacon`
- [Beacon VP (EJPRD) specification](https://github.com/ejp-rd-vp/vp-api-specs/tree/v4.0_spec) served
  at `<server>/<database>/api/beacon_vp`

### Definitions

Two terms recur throughout this documentation and the Beacon v2 framework:

- **Entry type** — a *category* of data the Beacon serves, such as Individuals, Genomic Variants, Datasets,
  Analyses, Cohorts and Runs. Each entry type maps to an EMX2 table, is associated with an ontology concept, and
  backs one model endpoint (e.g. `/individuals`, `/g_variants`). The available entry types and their schemas are
  described by the `/configuration` and `/entry_types` endpoints.
- **Entry** — a *single record* of an entry type, i.e. one row returned from the corresponding table. For example,
  `GET /individuals/Ind001` retrieves one entry of entry type Individuals.

### Setup

#### Create a database

The easiest way to enable Beacon v2 in MOLGENIS EMX2 is by choosing a Beacon-compatible database template for your database like `PATIENT_REGISTRY`. More
information about how to create a database is found [here](use_database.md).
This will add a number of tables that define the content of your Beacon v2, for
example [Analyses](<https://github.com/molgenis/molgenis-emx2/blob/master/data/_demodata/applications/patient_registry/Variant interpretation analyses.csv>)
and [Individuals](https://github.com/molgenis/molgenis-emx2/blob/master/data/_demodata/applications/patient_registry/Individuals.csv).
Using the `PATIENT_REGISTRY` database template including the example data will result in an instantly working Beacon v2
API.
The example data can be used as a reference on how to enter data into the system, but can be safely removed or replaced.

After setup, the API is available at `<server>/<database>/api/beacon`.
For instance, if your MOLGENIS runs at `https://emx2.test.molgenis.org` and your database name is `fdp` the Beacon v2
API is located at `https://emx2.test.molgenis.org/fdp/api/beacon`.

#### Endpoint metadata

All beacon-compliant database templates include an **Endpoint table**. This table contains the organizational data for the
endpoints displayed in your beacon's informational endpoints. You can edit this data using
the [Table Explorer](use_quickstart?id=_7-view-tables-data).

#### Load data

There are several ways to [load data](use_quickstart?id=_8-enter-data) in MOLGENIS EMX2. You can download the database
model in csv files (inside a zip container), or xls format. Edit these files and upload them again as
explained [here](use_quickstart?id=_9-download-your-data-schema)

### Endpoints

Starting from the root of the API, `<server>/<database>/api/beacon`, a number of endpoints are available.
Essentially, there are two types of endpoints:

- Endpoints part of the Beacon v2 [framework](https://docs.genomebeacons.org/framework/), such
  as `<server>/api/beacon/map`, and
- Endpoints part of the Beacon v2 [models](https://docs.genomebeacons.org/models/), such
  as `<server>/api/beacon/individuals`.

Framework endpoints for which GET requests are implemented are:

- `/`, `/info` and `/service-info` return Beacon metadata described in the GA4GH Service Info schema.
- `/configuration` returns configuration aspects and the definition of the entry types.
- `/map` returns a map (like a web sitemap) of the different endpoints implemented in this Beacon instance.
- `/entry_types` returns the section of the configuration that describes the entry types in this Beacon.

Model endpoints for which record-level GET and POST requests are implemented are:

- `/analyses` for entry type [Analyses](https://docs.genomebeacons.org/schemas-md/analyses_defaultSchema/). Data is
  retrieved from the _Analyses_ table.
- `/datasets` for entry type [Datasets](https://docs.genomebeacons.org/schemas-md/datasets_defaultSchema/). Returns the
  names and timestamps of available database schemas.
- `/g_variants` for entry
  type [Genomic Variations](https://docs.genomebeacons.org/schemas-md/genomicVariations_defaultSchema/). Data is
  retrieved from the _GenomicVariations_ table.
- `/runs` for entry type [Runs](https://docs.genomebeacons.org/schemas-md/runs_defaultSchema/). Data is retrieved from
  the _Runs_ table.
- `/individuals` for entry type [Individuals](https://docs.genomebeacons.org/schemas-md/individuals_defaultSchema/).
  Data is retrieved from the _Individuals_ table.
- `/biosamples` for entry type [Biosamples](https://docs.genomebeacons.org/schemas-md/biosamples_defaultSchema/). This
  endpoint gives counts and no records, see [Count people and samples](#count-people-and-samples).
- `/filtering_terms` returns a list of the filtering terms accepted by that Beacon instance.

### Permissions

By default, a new database with a Beacon profile will have **VIEWER** permission for all users including anonymous
requests. How to set up
permissions for a database is found [here](use_permissions.md).

Request are **Record** requests by default and therefor **VIEWER** permission on the data is needed to perform the
queries.
For GET request this can be altered via de requestedGranularity parameter:

`<server>/<database>/api/beacon/individuals/requestedsGranulariy=count`

For post request via query.requestedGranularity:

```{
"query": {
  "requestedGranularity": "count"
}
```

Beacon offers 3 different response types

- **Record** (complete response with the complete beacon model)
- **Count** (count the numbers occurrences for a particular model endpoint)
- **Boolean** (true/false, does the data exist in a given endpoint, given certain filters)

The following table shows how the MOLGENIS permissions relate to the Beacon response types:

|                | Record | Count                 | Boolean |
|----------------|--------|-----------------------|---------|
| **Viewer**     | ✅      | ✅                     | ✅       |
| **Count**      | ❌      | ✅ (exact counts)      | ✅       |
| **Aggregator** | ❌      | ✅ (exact counts > 10) | ✅       |
| **Range**      | ❌      | ✅ (step-size 10)      | ✅       |
| **Exists**     | ❌      | ❌                     | ✅       |

We have added the **Range** permission to handle inexact counts with a step size of 10 (e.g., 10, 20, 30, ..., 120, 130,
etc.). The **Aggregator** permission wil hide counts lower than 10, while the **Count** permission will always return
the exact count of records of a given request.

For example, if the exact count for a given request is **74**, a user with **Range** permission will see a count of
**80**, along with an additional description explaining within what range the exact count falls.

```"response": {
  "response": {
     "resultSets": [
      {
         "id": ...,
         "type": "dataset", 
         "exists": true,
         "resultCount": 80,
         "info": {
            "resultCountDescription": {
               "minRange": 71,
               "maxRange": 80
            }
         }      
      }
    ]
  }
```

### Queries

The Beacon v2 framework allows for a range of potential queries and filters. the `/filtering_terms` endpoint will
return a list of filtering terms accepted by your Beacon instance with the scope for which entry type the filtering term
is applicable. How these filter can be used is
explained [here](https://docs.genomebeacons.org/filters/#using-filters-in-queries)

#### ID queries

Simple identifier-based queries are accepted via GET on the endpoints for Analyses, Biosamples, Cohorts, Individuals and
Runs.
The identifier can be supplied in the URL path as follows:
`<server>/<database>/api/beacon/analyses/<id>`
For instance:

- `<server>/<database>/api/beacon/analyses/A01`
- `<server>/<database>/api/beacon/individuals/Ind001`
- `<server>/<database>/api/beacon/runs/SRR10903401`

It is also possible to search a model endpoint using an identifier of another entity type.
For example, to obtain all the runs for individual 'Ind001':
`<server>/<database>/api/beacon/individuals/Ind001/runs`

List of available links:

- `/analyses/<analysis-id>`
- `/analyses/<analysis-id>/g_variants`
- `/individuals/<individual-id>`
- `/individuals/<individual-id>/analyses`
- `/individuals/<individual-id>/biosamples`
- `/individuals/<individual-id>/g_variants`
- `/individuals/<individual-id>/runs`
- `/runs/<run-id>`
- `/runs/<run-id>/analyses`
- `/runs/<run-id>/g_variants`

#### Genomic queries

On genomic variation, a number of different genomic queries are accepted via GET and POST requests on the `/g_variants`
endpoint.

- Sequence
  query, [example](https://vkgl.molgeniscloud.org/Beacon/api/beacon/g_variants?start=32936732&referenceName=13&referenceBases=G&alternateBases=C)
- Bracket
  query, [example](https://vkgl.molgeniscloud.org/Beacon/api/beacon/g_variants?start=2347952&end=2547955&referenceName=20)
- Range
  query, [example](https://vkgl.molgeniscloud.org/Beacon/api/beacon/g_variants?start=32953990,32953999&end=32954003,32954015&referenceName=13)
- Gene query, [example](https://vkgl.molgeniscloud.org/Beacon/api/beacon/g_variants?geneId=TERC)

#### Count people and samples

A database that takes part in the [variants beta](use_variants.md) counts people on `/individuals` and samples on
`/biosamples`, per dataset. Other databases give an error when the URL of `/individuals` has a variant or `filters`, and for every
question on `/biosamples`. A question to the whole server skips the databases that cannot answer. These questions are not part of
`beacon_vp`.

| Parameter | Value |
|---|---|
| `referenceName`, `start`, `referenceBases`, `alternateBases` | one variant, with all four. `start` counts from 0. `19`, `chr19`, and `NC_000019.10` are the same |
| `referenceName`, `start`, `end` | a region, without bases. It covers the positions `start + 1` to `end` as counted from 1. A variant counts when it overlaps the region: from its position up to the last base of its reference allele, or up to `stop position` when it has no alleles. `start` must be below `end` |
| `assemblyId` | GRCh38, which is the default, a patch of it, hg38, or the accession `GCF_000001405.26` or later |
| `filters` | one or more terms with a comma between them. All must be true |
| `includeFiltered` | `true` also counts calls that failed a filter. This parameter is not part of Beacon v2 |

| Filter | Finds |
|---|---|
| `ICD10:G30` or `ICD-10:G30` | the code and its subcodes, such as `G30.1` |
| `ORPHA:15` | that Orphanet code |
| `cohort_role:case` or `cohort_role:control` | people who have that role in the dataset that is counted |

In a POST request, the variant goes in `requestParameters` and the terms go in `filters`. There, `"includeDescendantTerms": false`
leaves out the subcodes:

```json
{
  "query": {
    "requestedGranularity": "count",
    "requestParameters": {
      "referenceName": "19",
      "start": [44908683],
      "referenceBases": "T",
      "alternateBases": "C"
    },
    "filters": [{"id": "ICD10:G30", "includeDescendantTerms": false}]
  }
}
```

Beside a variant or `filters`, and on `/biosamples`, an unknown parameter or filter gives an error, also `geneId`, `end` beside bases, and two values for `start` or `end`. On a
database in the beta, `end` without `referenceName` and `start`, and `geneId` alone, give an error too, on `/individuals` and
`/biosamples`. A whole-server question gives the same error for them. In a
POST, `includeFiltered` goes in `requestParameters`.

You need the right to count on every table that the question uses. These are `Samples` and `Resources`, and depending on the
question `Individuals`, `Variant observations`, `Genomic variants`, `Clinical observations`, `Disease history`, and `Subpopulations`. If your rights differ
between these tables, Beacon rounds the counts by the weakest one. With **Aggregator**, a count below 10 shows as 10, and the total
is rounded up to a multiple of 10 unless one dataset holds all matches, so that the total does not reveal a small count. With the **Exists** permission, use
`requestedGranularity=boolean`: a count question gives an error. If you may see only some rows of one of these tables, you get an error.

The counts read `Variant observations`, one row for each sample of a person that carries a variant, identified by its person, its
variant and its sample. The observation holds no coordinates: Beacon joins `Genomic variants`, which holds one row for each distinct
variant with its build, chromosome, position and alleles. The VCF import makes the variant rows that are missing. `Variant
interpretations` name a person and a variant, and may name an observation of that person. The database refuses an observation of
another person, and a variant that differs from the variant of the observation. The counts do not read interpretations.
[Variants in a patient registry](use_variants.md#the-three-tables) describes the tables.

### Beacon JSLT templates

The Template Editor allows administrators to customize the data structure for each entry type in accordance with the
Beacon specification.

Use the Template Editor to define or edit the Beacon JSLT template used for each entry type (e.g., individual,
biosample, genomicVariant, cohort, etc.). This template governs how data retrieved from the underlying table is
formatted into the Beacon API response.
This enables more flexible data handling and ensures your data conforms to the GA4GH Beacon standard while supporting
your specific use cases.

#### Accessing the Template Editor
- Log in as admin.
- Go to the Admin menu.
- Click the Templates tab.
- Click on the entity type you want to configure.
- Select the target schema/database for the template.
- Edit the template using the built-in editor.
- Save your changes — they will be immediately applied to the API responses.


### Semantics

All tables and columns of the Beacon
v2 [EMX2 model](https://github.com/molgenis/molgenis-emx2/blob/master/data/_models/shared) are coded
with ontologies.
References to predefined lookup lists, such as _platformModel_ in _Runs_, point to OntologyTables such
as [SequencingInstrumentModels](<https://github.com/molgenis/molgenis-emx2/blob/master/data/_ontologies/Sequencing instrument models.csv>).
The complete list of ontology lookups can be
found [here](https://github.com/molgenis/molgenis-emx2/tree/master/data/_ontologies/).
These semantics help to disambiguate terms and facilitate interoperability, for instance by exporting the data via the
RDF API.

### Compliance

The MOLGENIS EMX2 Beacon v2 API was developed to be fully compliance
with [beacon-verifier](https://github.com/EGA-archive/beacon-verifier-v2) version v2. After setting up your beacon
api, this verifier can be used to check the validation of your beacon endpoint.

Note that not all variables from the Beacon v2 models have been implemented.
As per Beacon design philosophy, the variables and filter options of this implementation will grow and adapt to
community specific needs.

### Beacon VP

The Beacon VP spec is exactly modeled after the specification Virtual Platform EJP-RD specification v4
found [here](https://github.com/ejp-rd-vp/vp-api-specs/tree/v4.0_spec)

## Performance

To evaluate the real-world performance of our Beacon endpoint, we used the publicly available VKGL dataset, which
contains over 200K genomic variants and loaded this on a MOLGENIS instance running on an Azure virtual machine. We
expanded the dataset to a total of 5.4 million records by duplicating the variants. This allowed us to test various
queries and assess how performance scales as the dataset size increases.

### Azure VM

#### Dataset

[VKGL Public Consensus](https://vkgl.molgeniscloud.org/Public/tables/#/PublicConsensus)

#### Software

MOLGENIS version: v11.2.1.\
Database version: v21.\
PostgreSQL version: v14.10.

#### Hardware

[Azure B2ms](https://learn.microsoft.com/nl-nl/azure/virtual-machines/sizes-b-series-burstable) (2vCPU, 8GB memory)

#### Query performance

Median value of 9 request

- No parameters, `/g_variants`
- Gene id query, `/g_variants?geneId=COL3A1`
- Range query, `/g_variants?start=32953990,32953999&end=32954003,32954015&referenceName=13`

| nRecords | No params | geneId | range |
|----------|-----------|--------|-------|
| 200K     | 31ms      | 34ms   | 35ms  |
| 1M       | 36ms      | 30ms   | 38ms  |
| 2.0M     | 89ms      | 78ms   | 83ms  |
| 5.4M     | 1871ms    | 830ms  | 794ms |

#### Total request time

Median value of 9 request

| nRecords | No params | geneId | range |
|----------|-----------|--------|-------|
| 200K     | 129ms     | 152ms  | 138ms |
| 1M       | 143ms     | 131ms  | 154ms |
| 2.0M     | 170ms     | 166ms  | 200ms |
| 5.4M     | 2012ms    | 1023ms | 918ms |

### Local

To gain more insight on the influence of hardware, we also benchmarked performance on a local machine.

#### Hardware

MacBook PRO (M1 PRO, 16GB memory)

#### Query performance (median value of 9 request)

| nRecords | No params | geneId | range |
|----------|-----------|--------|-------|
| 200K     | 27ms      | 39ms   | 35ms  |
| 1M       | 54ms      | 89ms   | 75ms  |
| 2.0M     | 148ms     | 200ms  | 188ms |
| 5.4M     | 341ms     | 424ms  | 400ms |

#### Total request time (median value of 9 request)

| nRecords | No params | geneId | range |
|----------|-----------|--------|-------|
| 200K     | 141ms     | 143ms  | 176ms |
| 1M       | 164ms     | 181ms  | 160ms |
| 2.0M     | 218ms     | 220ms  | 229ms |
| 5.4M     | 472ms     | 527ms  | 504ms |
