# Variants in a patient registry

With this beta, a patient registry holds the variants, the samples that carry them, and what experts concluded about them. Researchers can then ask
[Beacon](dev_beaconv2.md) how many people or samples have a variant, a diagnosis, or both.

> **This is a beta.** The tables may change, and you may then have to load your variants again. Keep your VCF files.
> Beacon is the part that stays stable, so let other software use Beacon and not the tables.

Load a list of variants that you filtered first, such as the rare variants in the genes of interest. The server does not refuse a
file with all variant calls, but such a file makes loading and searching slow.

## Add the variant tables to a registry

For a new registry, choose the template `PATIENT_REGISTRY_BETA` when you [create the database](use_database.md).

For a registry that you made from the template `PATIENT_REGISTRY`:

1. Make a backup: download the registry as **csv.zip** under **Up/Download**.
2. Download the model file <a href="patient_registry_beta.csv" download>patient_registry_beta.csv</a>.
3. Ask an admin to upload that file under **Up/Download**. Only an admin can change the model of a registry.

Your data stays as it is. The registry gets:

| Table | What is new |
|---|---|
| `Variant observations` | a new table, with one row for each sample that carries a variant |
| `Genomic variants` | the column `carriers`, which lists the observations of the variant. The label `Variants` is only on registries that are created from a template, because the model file does not set it |
| `Variant interpretations` | the column `observed variant`, which links an interpretation to the sample that carries the variant |
| `Individuals` | the columns `subpopulations` and `variant interpretations` |
| `Subpopulations` | the column `cohort role`, which is `case` or `control` |

### The three tables

| Table | One row for | Made by |
|---|---|---|
| `Genomic variants`, labelled `Variants` | each distinct variant, with its build, chromosome, position and alleles | the VCF import for each new variant, or a curator, or an import such as GPAP |
| `Variant observations` | each sample that carries a variant, with zygosity, read depth and filter result | the VCF import, or a CSV upload |
| `Variant interpretations` | one judgement of a variant, general or for one sample | a curator, or an import |

The id of a variant that the import makes is `<build>:<chromosome>:<position>:<ref>:<alt>`, such as `GRCh38:19:44908684:T:C`. An
allele of more than 50 bases is written as its length and the first 16 characters of its SHA-256, such as `5001bp-0f1e2d3c4b5a6978`.
An observation is identified by its variant and its sample, so one sample carries a variant once.

An interpretation always names a variant. If it also names a sample in `observed variant`, the database accepts it only when
that sample carries that variant, so the interpretation is for that sample. Without `observed variant`, it is a general judgement of
the variant. The `individual` of an interpretation must be the person of its sample. The database does not check that.

The same holds for the `individual` of an observation. The VCF import fills it from the sample. In a CSV upload you must give the person of that sample, because the database does not check it, and Beacon counts the person that the observation names.

## Load variants from a VCF file

Before you load a file, check that the registry knows its samples:

- Each sample column in the file has the `id` of a row in `Samples`.
- That sample links to one person in `Individuals`.
- That sample has an experiment in `Experiments`.

Then load the file:

1. Open **Up/Download** and choose a `.vcf` or `.vcf.gz` file.
2. If the header of the file does not name the genome build, tick **The file uses genome build GRCh38**. The server reads the build
   from `##reference`, from `assembly=` in the `##contig` lines, and from the lengths of the chromosomes. Only GRCh38 can be loaded.
3. If the sample has several experiments, enter the **Experiment id**. This works for a file with one sample.
4. Click **Import**. The screen shows the progress of the load. At the end it says how many observations were added, updated,
   and skipped. A file with 50,000 variants takes less than a minute.

If the file has an error, the server loads nothing and says what is wrong.

You can load a corrected file again. Variants that were there are updated, and new ones are added. **A load removes nothing.** To
remove an observation that is not in the new file, delete its row in `Variant observations`.

The new rows appear in `Variant observations` and `Genomic variants` all at once, when the load ends. Wait until a load ends before you load the same file
again.

### Load with a script

Send the file to `/{schema}/api/vcf` with a [token](use_tokens.md). `assembly` and `experiment` are optional.

```bash
curl -H "x-molgenis-token: $TOKEN" --data-binary @variants.vcf.gz \
  "https://example.org/my-registry/api/vcf?assembly=GRCh38&experiment=EXP1"
```

Without `async=true`, the answer comes when the load is done. A proxy in front of the server may end such a long request while the
load goes on.

```json
{"message": "Added 12, updated 3 and skipped 1 observed variants", "added": 12, "updated": 3, "skipped": 1}
```

With `async=true`, the answer is a task at once, as for an excel or zip upload. The task ends with the same message.

You need the rights to insert and update rows in `Variant observations`, to insert rows in `Genomic variants`, and to read `Samples` and `Experiments`.

### What the import does with your file

| In the file | In the registry |
|---|---|
| Several variants on one line | one observation for each variant, in its shortest form |
| A variant that has no row in `Genomic variants` | a new row there, with its build, chromosome, position and alleles. A row that exists stays as it is |
| A sample and a variant that are in the registry | the observation is updated, also when the experiment differs |
| `19`, `chr19`, or `NC_000019.10` | chromosome `19` |
| `chrM`, `M`, or `MT` | chromosome `MT` |
| `*`, symbolic variants such as `<DEL>`, and other chromosomes | skipped, and counted as skipped |
| `FILTER`, and `FT` for one sample | `PASS`, or the names of the filters that failed. `.` gives an empty filter, which counts as passed |
| The sample that `##normal_sample` names | no rows |

A file in VCF version 4.4 or later does not load yet.

On a server that ran before this beta, the chromosome `MT` may be missing, and the import then skips mitochondrial variants. The
list of chromosomes is refreshed when an admin creates a database from a patient registry template on that server.

## Load variants and interpretations from CSV files

You can upload variants, observations and interpretations as any other [table](use_tables.md). Load them in this order.

`Genomic variants.csv`:

```text
id,genomic assembly id,chromosome,start position,reference allele,alternate allele
GRCh38:19:44908684:T:C,GRCh38,19,44908684,T,C
```

`Variant observations.csv`:

```text
variant,sample,individual,genomic assembly id,chromosome,start position,reference allele,alternate allele
GRCh38:19:44908684:T:C,S1,P1,GRCh38,19,44908684,T,C
```

`Variant interpretations.csv`, one for the sample and one general:

```text
id,individual,variant,observed variant
VI1,P1,GRCh38:19:44908684:T:C,S1
VI2,,GRCh38:19:44908684:T:C,
```

The observation repeats the build, chromosome, position and alleles of its variant, because Beacon counts them without a join. The VCF
import writes the same values in both tables. The start position counts from 1, as in a VCF file. Write the chromosome as `19` or `MT`,
not `chr19`. Write alleles in capitals and in their shortest form, so `T` and `C`, not `TAG` and `CAG`. Beacon does not find a row in
another form. A question may use any form, because Beacon makes it shortest first.

Beacon does not read interpretations. Linking an interpretation to an observation changes no count.

## Record cases and controls

1. In `Subpopulations`, add a group for the cases and one for the controls of a study. The study is the `resource` of the group.
   Choose the `cohort role` of each group.
2. In `Individuals`, add the groups of each person under `subpopulations`. In a CSV file, use the columns `subpopulations.resource`
   and `subpopulations.name`. A column `subpopulations` alone is ignored.

The same person can be a case in one study and a control in another.

## Ask Beacon

This question asks how many people have a variant:

```text
https://example.org/my-registry/api/beacon/individuals?requestedGranularity=count&referenceName=19&start=44908683&referenceBases=T&alternateBases=C
```

Beacon counts positions from 0, so `start` is the position in the VCF file minus 1.

To try questions without writing URLs, open **Beacon** in the menu of the registry in the new interface. The screen shows the URL of each question
that it sends.

Beacon gives a total, and a count for each dataset. The datasets are the rows of `Resources` that are linked under
`included in resources`:

- For a question with a variant, the sample with the variant decides the dataset.
- For a question with only filters, a person counts in their own datasets and in those of their samples.
- A person or sample in no dataset counts in the total only, so the total can be more than the sum of the datasets.

Change the question as follows:

| You want | Change |
|---|---|
| samples and not people | `biosamples` for `individuals` |
| any variant in a region | `end` for `referenceBases` and `alternateBases`, such as `start=44905000&end=44910000` for the VCF positions 44905001 to 44910000 |
| people with a diagnosis | `filters=ICD10:G30`, which also finds subcodes such as `G30.1`, or `filters=ORPHA:15` |
| cases or controls | `filters=cohort_role:case` or `filters=cohort_role:control` |
| several conditions that must all be true | the filters with a comma between them, such as `filters=ICD10:G30.1,cohort_role:case` |
| also calls that failed a filter | `includeFiltered=true`, which is our own addition to Beacon |

You can leave out the variant and ask only with filters. [Beacon v2](dev_beaconv2.md#count-people-and-samples) describes the
requests in full, with the rights that they need.

### What a count does not tell you

- **Zero does not mean that nobody has the variant.** Somebody may have filtered it out before the file was loaded.
- A call that failed a filter does not count, unless you ask for it with `includeFiltered=true`.
- A sample counts only in its own datasets. If a person is a case in one study, and the sample with the variant belongs to another
  study, the question for the variant and `cohort_role:case` counts that person in neither.
- Only variants on GRCh38 count.
- In a region question, a variant counts when it overlaps the region. A deletion that starts before the region counts when its last
  base is inside it.
- Counts can be rounded, depending on your permission. With **Range**, a count is rounded up to a multiple of 10. With
  **Aggregator**, a count below 10 shows as 10. The total is exact only when one dataset holds all matches. Otherwise it is
  rounded up to a multiple of 10.

## Limits of the beta

- The form in the new interface lists the observations of all samples when you link an interpretation. Choose one of the same
  person.
- One experiment holds one set of variants. Results of two variant callers for the same experiment are not kept apart.
- Beacon does not list studies under `/cohorts`.
- `/g_variants` lists the rows of `Genomic variants`, in the beta each variant that an import made, and its positions count from 1.
- If the model changes during the beta, you remove the links to `Variant observations`, delete that table, upload the new model file,
  and load your variants again. You lose the links from interpretations, and you may have to enter the subpopulations again.
