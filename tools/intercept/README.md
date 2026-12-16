# INTERCEPT convert job

This job fills the INTERCEPT schema from a schema made with the INTERCEPT_STAGING profile.
A second Scripts row fills the catalogue entry of the questionnaires.

Each run reads the staging schema and checks that no answer is lost.
Then it builds one zip and posts it once to the target schema.
A failed run leaves the target as it was.
The output file of the run is its report.

## Install

Create a schema from the template `INTERCEPT_STAGING`, for example `intercept_staging`.
This adds two rows to the table `Scripts` in the schema `_SYSTEM_`:

- `INTERCEPT convert` fills a target schema with the converted model and data.
- `INTERCEPT catalogue convert` fills the catalogue entry.

Each row carries the converter as its extra file, built from `tools/intercept/src` with the server.
Creating another schema from the template replaces the script and the extra file, and keeps `cron` and `cronUser`.

## Before the first run

1. If the target schema does not exist, the first run creates it and its tables. Only a user who may create schemas can start that run. For anyone else, the run stops before it changes anything and names the missing schema.
2. For the catalogue row, an admin creates the schema `catalogue` from the template `DATA_CATALOGUE`.
3. The server needs access to PyPI. Every run installs its dependencies from there.
4. The server needs Python 3.9 or newer as `python3`.

## Run by hand

An admin opens the Scripts page of the tasks app and clicks Submit on a row.
The Parameters field starts with the row's template:

```
--source intercept_staging --target intercept
--source intercept_staging --catalogue catalogue-demo
```

`catalogue-demo` is the schema the catalogue app shows on a demo or preview server.
On another server, change it to that server's catalogue schema.
Text after `#` is a comment.
Without parameters, the rows read `intercept_staging` and write `intercept` and `catalogue-demo`.

Type `--help` to get the list of parameters in the job log.

## Run on a schedule

To run a row on a schedule, fill in `cron`, for example `0 0 3 * * ?` for 03:00 every day, and fill in `cronUser`.
A scheduled run gets no parameters, so it uses the schema names in the row's script text.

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
