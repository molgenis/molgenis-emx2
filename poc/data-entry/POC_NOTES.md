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

## Measurements

Filled in per step.

## Open points (not covered by the PoC)

- Accessibility and i18n of the new screens.
- Anonymous or public forms (writes are gated by row-level security; a public form is an authorisation question).
- Overlap with the unmerged YAML model format branches (`feat/yaml-model-format`, `mswertz/feat/yaml_profile_format`).
