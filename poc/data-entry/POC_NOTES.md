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
| 3.1 | 3 | Every cell is a text cell. Bool, enum and date are typed and parsed (`ja`/`yes`/`1`, `31-12-2026`, decimal comma) | No dropdown for enum or bool, no date picker; the user must know the allowed values | Cell editors per type with `VGridVueEditor` (RevoGrid supports Vue editors), wrapping the existing Tailwind inputs | Yes | M | — |
| 3.2 | 3 | A reference is typed as the key of the other row, without autocomplete; composite keys and references to other schemas are read-only | The user must know the ids (`P0003`); `refLabel` is not used | A ref cell editor that reuses the `RefSelect` queries; show `refLabel`, write the key | Yes | M | — |
| 3.3 | 3 | ref_array, file, ontology, array and refback columns are read-only | Many real tables have these columns | Open the row in the existing `EditModal` from the sheet, or a side panel | Yes | M | — |
| 3.4 | 3 | Live validation imports `getColumnError` from the legacy `molgenis-components` | The Tailwind app depends on the Bootstrap library; validation runs manager-written JavaScript with `new Function` | Move validation to `metadata-utils`, with a safe expression evaluator shared by form and sheet (see step 6) | Yes | M | — |
| 3.5 | 3 | Check sends rows that already have client errors to the server | The same error is shown twice, or as an unmapped whole-row error (`For input string: "abc"`) | Server maps type errors to their column (1.2); the client merges by cell (done in the PoC by letting the client message win) | Yes | S | Playwright run: row 4 `abc` |
| 3.6 | 3 | Save sends the whole row (original + edits) with `PUT` | A column that someone else changed in the meantime is overwritten | Step 4 | — | — | — |
| 3.7 | 3 | A paste below the last row is cut off; the user must click "Add 20 rows" first | Pasting 500 new rows from Excel needs many clicks | Grow the grid before the paste is applied (RevoGrid `beforepasteapply` / range events) | Yes | S | — |
| 3.8 | 3 | No undo/redo, no delete of rows | Expected spreadsheet behaviour | Keep a history of change sets; delete as a marked row that Save sends with `DELETE` | Yes | M | — |
| 3.9 | 3 | Unsaved changes are only guarded on paging and search (`window.confirm`) | Leaving the page loses the changes | Route guard plus `beforeunload` | Yes | S | — |
| 3.10 | 3 | Paste was tested with a synthetic `paste` event (tab-separated text) in headless Chromium | **Assumption**: real Excel and Google Sheets clipboards behave the same | Test by hand with Excel, LibreOffice and Google Sheets in step 6 | ? | S | — |
| 4.1 | 4 | The client reads `mg_updatedOn` of the changed rows just before `PUT`, and stops when one differs | Race: someone can still save between the read and the write | Send the version with each row; `SqlTable.updateBatch` adds `WHERE mg_updatedOn = ?` and reports rows that matched 0 times as conflicts, in the same transaction | Yes | M | Playwright run: a `PATCH` by "someone else" between edit and Save is detected; nothing is saved |
| 4.2 | 4 | Only for tables with one key column that is not a reference | Composite keys are common in EMX2 models | Comes for free with 4.1 (the server knows the key) | Yes | — | — |
| 4.3 | 4 | A conflict stops the whole save; the user must copy, reload and redo | Coarse; loses time with many rows | Save the rows without conflict; show "yours / theirs" per conflicting cell and let the user pick | Yes | M | — |
| 4.4 | 4 | Version per row (timestamp) | Two people who change different columns of the same row get a conflict | Compare the original values of only the edited cells (send them as a precondition) | Yes | M | — |
| 4.5 | 4 | Who changed the row comes from `mg_updatedBy` | The changelog (`mg_changelog`) has the details but is opt-in and only for managers | Show the changed values from the changelog when it is on | Yes | S | — |
| 5.1 | 5 | A separate page `/{schema}/{table}/form` that uses `useForm` and `FormField` directly; `EditModal` and `Fields` are not changed | The steps logic lives in a page of `apps/ui`, not in the shared library | A `SteppedForm` component in `tailwind-components`, used by this page and by an opt-in mode of `EditModal` | Yes | M | — |
| 5.2 | 5 | Insert only | Editing an existing row in steps is not possible | Load the row by key, as `[entity].vue` does | Yes | S | — |
| 5.3 | 5 | A refback (here: medications) cannot be filled in before the row is saved ("This Medication can only be filled in after you have saved") | A repeating group, as in REDCap, is a core survey feature | Keep the child rows in the client and insert parent and children in **one** GraphQL request; that already runs as one transaction | Yes | M | Playwright run, step 3 |
| 5.4 | 5 | A step is validated by calling `onBlurColumn` for each field | Marks all fields as visited; uses an event handler as an API | `useForm.validateColumns(ids)` returning the errors | Yes | S | — |
| 5.5 | 5 | — (finding) | **One invalid expression breaks the whole form** with a 500 page (`Unexpected identifier 'medication'`). The model upload accepted `uses medication === true` (column name with a space instead of the id `usesMedication`) | Check expressions when the model is saved (the backend has `JavaScriptParser`); catch errors per expression in `useForm`; and the step 6 DSL, which can give a message like "column `uses medication` is called `usesMedication` in expressions" | Yes | S | My own demo model had this error; fixed in this PR |
| 5.6 | 5 | The pregnancy step is hidden by the `visible` of its field, not of the section | The `visible` of a SECTION is ignored by the Tailwind form; a datamanager must repeat the condition on every field | Use the `visible` of SECTION and HEADING (done on the `feat/yaml-model-format` branch) | Yes | S | — |
| 5.7 | 5 | The error count on the active step is red on blue | Low contrast | Use a badge with theme colours | Yes | S | Screenshot |
| 5.8 | 5 | No "save and continue later" | Long forms need it; `mg_draft` exists | Save as draft after each step | Yes | S | — |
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

### Step 3: edit, check, save

Playwright on the dev server, `Sample` table:

| What | Result |
|---|---|
| Paste 200 cells into one column (20 invalid), incl. live client validation | screen updated in ~20 ms |
| Check 199 changed rows on the server (savepoint per row) | 882 ms, 20 errors found, nothing saved |
| Check 4 changed rows | ~150–180 ms |
| Edit 2 rows + paste 2 new rows (decimal comma, `31-12-2026`), Check, Save | `upserted 4 records`; values verified with the JSON rows API |

`?clientvalidation=off` turns off the live validation to compare; it made no visible difference at 200 rows.

### Step 5: form in steps

Playwright on `/poc intake/Patient/form`: steps are the SECTIONs of the model; the pregnancy step appears when `sex` is `female`; the description of a SECTION is the intro of its step; `weeks = 50` is refused on Next with the message of the `validation` expression; Submit saved the row (checked with the JSON rows API).

**Conclusion:** with the model as it is, a stepped page already gives most of the "survey feel". What is missing is in the shortcut log: repeating groups (5.3), robust expressions (5.5) and section-level conditions (5.6).

## Open points (not covered by the PoC)

- Accessibility and i18n of the new screens.
- Anonymous or public forms (writes are gated by row-level security; a public form is an authorisation question).
- Overlap with the unmerged YAML model format branches (`feat/yaml-model-format`, `mswertz/feat/yaml_profile_format`).
