# INTERCEPT convert job

This job fills the INTERCEPT schema from a schema made with the INTERCEPT_STAGING profile.
A second Scripts row fills the catalogue entry of the questionnaires.

Each run reads the staging schema and checks that no answer is lost.
Then it builds one zip and posts it once to the target schema.
A failed run leaves the target as it was.
The output file of the run is its report.

## Before the first run

1. An admin creates the target schema, for example `intercept`. The first run makes its tables.
2. For the catalogue row, an admin creates the schema `catalogue`.
   It needs the tables Collections, Networks, Collection events, Tables, Variables and Variable values.
   A schema made from the DATA_CATALOGUE template has them.
3. The server needs access to PyPI. Every run installs its dependencies from there.
4. The server needs Python 3.9 or newer as `python3`.

## Build the extra file

Zip the contents of `tools/intercept/src`, so that the folder `intercept` is at the root of the zip:

```
cd tools/intercept/src
zip -r ../intercept.zip intercept -x '*/__pycache__/*'
```

## Add the rows

Open the table `Scripts` in the schema `_SYSTEM_`. Add two rows with these values.

| Column                | Target row          | Catalogue row                 |
|-----------------------|---------------------|-------------------------------|
| `name`                | `INTERCEPT convert` | `INTERCEPT catalogue convert` |
| `type`                | `python`            | `python`                      |
| `dependencies`        | `requests>=2.31`    | `requests>=2.31`              |
| `extraFile`           | `intercept.zip`     | `intercept.zip`               |
| `outputFileExtension` | `csv`               | `csv`                         |

Script of the target row:

```python
from intercept.job import run

run(source="intercept_staging", target="intercept")
```

Script of the catalogue row:

```python
from intercept.job import run

run(source="intercept_staging", catalogue="catalogue")
```

Replace the schema names with your own.
The Scripts table stores no parameters, so the names go in the script text.

## Run on a schedule

To run a row on a schedule, fill in `cron`, for example `0 3 * * *`, and fill in `cronUser`.

- A cron run starts only when an admin or the `cronUser` last changed the row.
  Otherwise it ends in ERROR before the script starts.
- A run without a `cronUser` has no token. It fails on its first call to the API.
- An admin may name any user as `cronUser`, for example a functional account with only the rights the job needs.
  Other users may name only themselves.

A run you start by hand gets your token.

## Read the result

The output file is a CSV. It has one line per table with its row count.
It also has one line for each row that is in the target but no longer in staging.
The job does not delete those rows.

A `draft` line names a questionnaire row that the job saved as a draft, and says why.
The reason is either the assignment status, when the assignment is not COMPLETED, or the required questions that have no answer.

The run ends in ERROR when an answer would be lost, when the server refuses a request, or when the upload conflicts with the target.
