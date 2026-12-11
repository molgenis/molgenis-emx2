# PoC: easier data entry in EMX2

This PoC explores two ideas:

1. **Form definition**: a datamanager describes steps, conditions and help texts on top of the data model, so data entry feels like a survey tool.
2. **Spreadsheet editor**: bulk insert and edit in the browser, instead of download → Excel → upload.

The PoC is not meant to be merged. Each building block is a separate branch and draft PR, stacked on the previous one, so that each block can be reviewed on its own:

| Step | Branch | What |
|---|---|---|
| 0 | `poc/data-entry-0-base` | This log, a demo model and a load script |
| 1 | `poc/data-entry-1-validate` | Backend: validate rows without saving, return all errors |
| 2 | `poc/data-entry-2-sheet-grid` | Spreadsheet: read-only grid, grid library comparison |
| 3 | `poc/data-entry-3-sheet-edit` | Spreadsheet: edit, paste, check, save |
| 4 | `poc/data-entry-4-sheet-conflicts` | Spreadsheet: detect changes by others |
| 5 | `poc/data-entry-5-stepped-form` | Form in steps, from the existing sections |
| 6 | `poc/data-entry-6-form-definition` | Form definition as a table setting, with a live editor |

## Run it

1. Give this worktree its own Postgres and `.env` (see `docs/molgenis/dev_quickstart.md`, "Parallel dev stacks").
2. Start the backend: `./gradlew dev`.
3. Load the demo schema: `poc/data-entry/load.sh --reset` (schema `poc intake`: 200 patients, 3000 samples).
4. Start the UI: `cd apps/ui && pnpm dev`.

## Shortcut log

Every quick-and-dirty choice gets one row. "Clean" describes what a mergeable version needs. Size: S (< 1 day), M (days), L (weeks).

| # | Step | Shortcut | Why it is dirty | Clean variant | Feasible? | Size | Evidence |
|---|---|---|---|---|---|---|---|
| 0.1 | 0 | Demo model and data live in `poc/data-entry/`, loaded with a shell script | Not part of a profile or the demo data sets | Add a `_profiles` entry if the demo is kept | Yes | S | — |
| 1.1 | 1 | `RowValidator` lives in the webapi module and casts `Database` to `SqlDatabase` to run `SAVEPOINT` and `SET CONSTRAINTS` | Breaks the layering rule: higher modules must not use `molgenis-emx2-sql` | Add `Table.validate(rows, mode)` to the core interface, implemented in `SqlTable` | Yes | M | — |
| 1.2 | 1 | The column of an error is found with a regex on the message (`column 'x'`, `Key (x)=`) | Breaks when a message changes; misses errors without a column name | Validators fill `MolgenisException.details` (exists, unused) with column and row; GraphQL returns them in `extensions` | Yes | M | `RowValidatorTest` checks the column for required, validation and foreign key errors |
| 1.3 | 1 | The planned roll back is detected with a flag | `SqlDatabase.tx` wraps every exception in a new `SqlMolgenisException` **without the cause**, so the cause chain is lost | Keep the cause in `SqlMolgenisException(String, Exception)`; needed anyway for structured errors (1.2) | Yes | S | First test run: all 4 tests failed on the lost cause |
| 1.4 | 1 | One row at a time (savepoint per row) | About 10× slower than one batch save | Validate the batch first in one rolled-back transaction; only when it fails, fall back to row by row. Or collect validator errors per row inside `SqlRowProcessor` (Java checks) and only use savepoints for database errors | Yes | M | See measurements |
| 1.5 | 1 | A row may refer to an earlier row in the batch, not to a later one | Order of rows in a paste decides if a reference is valid | Second pass for rows that failed on a foreign key only; or sort by dependency | Yes | S | `savepointsRejectAReferenceToALaterRowInTheBatch` |
| 1.7 | 1 | One error per row: validation stops at the first error in a row | A row with a missing required value **and** an invalid value only shows the invalid value; the user fixes, checks again, and finds the next | Let `SqlRowProcessor` run all validators for a row and collect their errors before it throws | Yes | S | HTTP test: row `X3` misses `collected on` and has `volume -3`; only the volume error comes back |
| 1.8 | 1 | Foreign key errors show the raw Postgres text (`SQL [SET CONSTRAINTS ALL IMMEDIATE]; ERROR: insert or update on table ...`) | Not understandable for a datamanager | Translate to "Patient `NOPE` does not exist" when the error is mapped to a column (1.2) | Yes | S | HTTP test |
| 2.1 | 2 | Only RevoGrid is built; AG Grid Community is ruled out on paper | — | — | — | — | `ag-grid-community@37` has only the interfaces for clipboard, cell range and fill handle; the code is in `ag-grid-enterprise` (paid). `ag-grid-vue3@37` needs `vue ^3.5.43`; the apps use `3.5.22`. RevoGrid `@4.34.0` (MIT) has `revogr-clipboard` and `autofill.service` in the free package |
| 2.2 | 2 | A new proxy route `apps/ui/server/routes/[schema]/api/json/[...].ts` | The generic `[schema]/api/[...]` proxy of `ui` only forwards the **last** path segment (`/s/api/json/T` becomes `/s/api/T`), so it cannot reach the JSON rows API | Fix the generic proxy to forward the whole path; check the other callers first (see `dev_apps.md`, "How requests reach the backend") | Yes | S | Reading `apps/ui/server/routes/[schema]/api/[...].ts` |
| 2.3 | 2 | Plain previous/next paging, 500 rows a page (`?pagesize=` to try more), only free-text search | The table explorer has filters, sorting and column choice; the sheet has none of them | Reuse `useFilters` and the `ITableSettings` of `TableEMX2`, so the sheet is a view mode of the table explorer, not a separate page | Yes | M | — |
| 2.4 | 2 | RevoGrid theme `compact`, light only | Dark mode and the other themes do not apply to the grid | Map the RevoGrid CSS variables to the Tailwind theme tokens | Yes | S | Screenshot in dark mode: the page is dark, the grid stays light |
| 2.5 | 2 | Cell text is made by a generic `toCellText`: a reference shows its key, a composite key is joined with ` / ` | `refLabel` is ignored, so a reference may show an id that people do not know | Use `refLabel`/`refLabelDefault` for display, and keep the key for writing | Yes | S | — |
| 2.6 | 2 | `pnpm add` reformatted a large part of `pnpm-lock.yaml` | Noise in the diff | Add the dependency in a PR of its own, after a lockfile refresh on master | Yes | S | `git diff --stat` |
| 1.6 | 1 | Endpoint `POST /{schema}/api/json/{table}/_validate` next to the JSON rows API | Ad-hoc route; not in OpenAPI or GraphQL | A `dryRun: true` argument on the GraphQL `insert`/`update`/`save` mutations and on `/api/json` | Yes | S | — |

## Measurements

### Step 1: validate without saving

`RowValidatorTest.measureDuration`, local Postgres 15 in Docker, 1000 rows into `Sample` of which 100 have a missing reference:

| Strategy | Rows | Errors found | Time |
|---|---|---|---|
| Savepoint per row, one transaction | 1000 | 100 | ~3.9 s |
| Transaction per row | 1000 | 100 | ~3.0 s |
| Baseline: one batch save of the 900 valid rows | 900 | — | ~0.34 s |

Conclusion: collecting **all** errors works with the existing write path, but row by row costs about 3–4 ms per row. That is fine for a paste of a few hundred rows, too slow for 10,000. See 1.4 for the clean variant.

### Step 2: read-only grid

Dev server, `Sample` table, 6 columns, local backend:

| What | Result |
|---|---|
| 500 rows (JSON rows API + count) | loaded in ~155 ms |
| 3000 rows in one page | loaded in ~460 ms, grid rendered ~1 s after navigation |
| Size of RevoGrid | ≤ 975 kB raw, ≤ 219 kB gzip for all its ESM chunks (upper bound); only loaded on the sheet page |

## Open points (not covered by the PoC)

- Accessibility and i18n of the new screens.
- Anonymous or public forms (writes are gated by row-level security; a public form is an authorisation question).
- Overlap with the unmerged YAML model format branches (`feat/yaml-model-format`, `mswertz/feat/yaml_profile_format`).
