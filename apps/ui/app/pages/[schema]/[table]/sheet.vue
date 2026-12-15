<script setup lang="ts">
import { computed, ref, shallowRef, watch } from "vue";
import { useRoute } from "#app/composables/router";
import { definePageMeta } from "#imports";
import { useHead } from "#app";
import VGrid, { VGridVueEditor } from "@revolist/vue3-datagrid";
import fetchTableMetadata from "../../../../../tailwind-components/app/composables/fetchTableMetadata";
import fetchMetadata from "../../../../../tailwind-components/app/composables/fetchMetadata";
import fetchGraphql from "../../../../../tailwind-components/app/composables/fetchGraphql";
import Container from "../../../../../tailwind-components/app/components/Container.vue";
import PageHeader from "../../../../../tailwind-components/app/components/PageHeader.vue";
import BreadCrumbs from "../../../../../tailwind-components/app/components/BreadCrumbs.vue";
import Button from "../../../../../tailwind-components/app/components/Button.vue";
import type { Crumb } from "../../../../../tailwind-components/types/types";
import { getColumnError } from "../../../../../molgenis-components/src/components/forms/formUtils/formUtils";
import {
  referredSchemaIds,
  sheetColumns,
  toCellText,
  type ISheetColumn,
} from "../../../util/poc/sheetColumns";
import { parseCell } from "../../../util/poc/sheetCells";
import { joinRefs, RefLookup, splitRefs } from "../../../util/poc/sheetRefs";
import RefCellEditor from "../../../components/poc/RefCellEditor.vue";

definePageMeta({ layout: "wide" });

type JsonRow = Record<string, unknown>;
type TextRow = Record<string, string>;
type CellErrors = Record<string, string>;
const ROW_ERROR = "_row";

const route = useRoute();
const PAGE_SIZE = Number(route.query.pagesize) || 500;
const CLIENT_VALIDATION = route.query.clientvalidation !== "off";
const schemaId = route.params.schema as string;
const tableId = route.params.table as string;
useHead({ title: `${tableId} sheet - ${schemaId} - Molgenis` });

const tableMetadata = await fetchTableMetadata(schemaId, tableId);
const schemaMetadata = await fetchMetadata(schemaId);
const tablesBySchema: Record<string, typeof schemaMetadata.tables> = {
  [tableMetadata.schemaId || schemaId]: schemaMetadata.tables,
};
for (const otherSchemaId of referredSchemaIds(tableMetadata)) {
  try {
    tablesBySchema[otherSchemaId] = (await fetchMetadata(otherSchemaId)).tables;
  } catch {
    console.warn(
      `Cannot read schema ${otherSchemaId}; its references stay read-only.`
    );
  }
}
const columns = sheetColumns(tableMetadata, tablesBySchema);
const refColumns = columns.filter((column) => column.refTarget);
const lookup = new RefLookup();
const editors = { ref: VGridVueEditor(RefCellEditor) };

const originals = shallowRef<JsonRow[]>([]);
const originalTexts = shallowRef<TextRow[]>([]);
const gridRows = shallowRef<TextRow[]>([]);
const version = ref<number>(0);
const serverErrors = ref<Record<number, CellErrors>>({});
const count = ref<number>(0);
const offset = ref<number>(0);
const search = ref<string>("");
const loadMillis = ref<number>(0);
const message = ref<string>("");
const messageIsError = ref<boolean>(false);
const busy = ref<boolean>(false);
const versions = shallowRef<Record<string, string>>({});
const keyColumn =
  columns.filter((column) => column.key).length === 1
    ? columns.find((column) => column.key)!
    : undefined;

function toTextRow(row: JsonRow): TextRow {
  return Object.fromEntries(
    columns.map((column) => [column.id, toCellText(row[column.id], column)])
  );
}

function emptyTextRow(): TextRow {
  return Object.fromEntries(columns.map((column) => [column.id, ""]));
}

function isNew(rowIndex: number): boolean {
  return rowIndex >= originals.value.length;
}

function isChanged(rowIndex: number, columnId: string): boolean {
  const text = gridRows.value[rowIndex]?.[columnId] ?? "";
  return isNew(rowIndex)
    ? text !== ""
    : text !== originalTexts.value[rowIndex]?.[columnId];
}

const changedRowIndexes = computed<number[]>(() => {
  version.value;
  return gridRows.value
    .map((_, rowIndex) => rowIndex)
    .filter((rowIndex) =>
      columns.some((column) => isChanged(rowIndex, column.id))
    );
});

/** The row as the JSON rows API expects it: the original row with the edited cells parsed. */
function toJsonRow(rowIndex: number): { row: JsonRow; errors: CellErrors } {
  const row: JsonRow = isNew(rowIndex) ? {} : { ...originals.value[rowIndex] };
  const errors: CellErrors = {};
  for (const column of columns) {
    if (column.kind === "complex" || !isChanged(rowIndex, column.id)) continue;
    const parsed = parseCell(
      column,
      gridRows.value[rowIndex]![column.id] ?? ""
    );
    row[column.id] = parsed.value;
    if (parsed.error) errors[column.id] = parsed.error;
  }
  return { row, errors };
}

function refParts(column: ISheetColumn, text: string): string[] {
  return column.kind === "refs"
    ? splitRefs(text)
    : text.trim()
    ? [text.trim()]
    : [];
}

function refErrorOrPending(
  column: ISheetColumn,
  text: string
): string | "pending" | undefined {
  const messages: string[] = [];
  for (const part of refParts(column, text)) {
    const resolution = lookup.cached(column.refTarget!, part);
    if (!resolution) return "pending";
    if (resolution.status === "none") {
      const hint = resolution.suggestions.length
        ? ` Did you mean: ${resolution.suggestions.join(", ")}?`
        : "";
      messages.push(`'${part}' is not in ${column.refTarget!.tableId}.${hint}`);
    } else if (resolution.status === "ambiguous") {
      const choices = resolution.options.map((option) => option.key).join(", ");
      messages.push(`'${part}' matches more than one: ${choices}. Choose one.`);
    }
  }
  return messages.length ? messages.join(" ") : undefined;
}

const pendingRefCells = computed<number>(() => {
  version.value;
  let pending = 0;
  for (const rowIndex of changedRowIndexes.value) {
    for (const column of refColumns) {
      if (!isChanged(rowIndex, column.id)) continue;
      if (
        refErrorOrPending(
          column,
          gridRows.value[rowIndex]![column.id] ?? ""
        ) === "pending"
      )
        pending++;
    }
  }
  return pending;
});

/**
 * Looks up the references in the changed cells, and replaces a matched label or a different
 * spelling by the key, so that the cell shows what will be saved.
 */
async function resolveChangedRefs() {
  const changed = changedRowIndexes.value;
  for (const column of refColumns) {
    const texts = changed
      .filter((rowIndex) => isChanged(rowIndex, column.id))
      .flatMap((rowIndex) =>
        refParts(column, gridRows.value[rowIndex]![column.id] ?? "")
      );
    if (texts.length) await lookup.resolve(column.refTarget!, texts);
  }
  let rewritten = false;
  for (const rowIndex of changed) {
    for (const column of refColumns) {
      const text = gridRows.value[rowIndex]![column.id] ?? "";
      if (!isChanged(rowIndex, column.id) || !text) continue;
      const keys = refParts(column, text).map((part) => {
        const resolution = lookup.cached(column.refTarget!, part);
        return resolution?.status === "ok" ? resolution.key : part;
      });
      const normalized = column.kind === "refs" ? joinRefs(keys) : keys[0]!;
      if (normalized !== text) {
        gridRows.value[rowIndex]![column.id] = normalized;
        rewritten = true;
      }
    }
  }
  if (rewritten) gridRows.value = [...gridRows.value];
  version.value++;
}

let resolveTimer: ReturnType<typeof setTimeout> | undefined;
watch(pendingRefCells, (pending) => {
  clearTimeout(resolveTimer);
  if (pending) resolveTimer = setTimeout(resolveChangedRefs, 250);
});

function usedValues(column: ISheetColumn): string[] {
  const counts = new Map<string, number>();
  for (const row of gridRows.value) {
    for (const part of refParts(column, row[column.id] ?? "")) {
      counts.set(part, (counts.get(part) ?? 0) + 1);
    }
  }
  return [...counts].sort((a, b) => b[1] - a[1]).map(([key]) => key);
}

const clientErrors = computed<Record<number, CellErrors>>(() => {
  const result: Record<number, CellErrors> = {};
  for (const rowIndex of changedRowIndexes.value) {
    const { row, errors } = toJsonRow(rowIndex);
    for (const column of refColumns) {
      if (!isChanged(rowIndex, column.id)) continue;
      const error = refErrorOrPending(
        column,
        gridRows.value[rowIndex]![column.id] ?? ""
      );
      if (error && error !== "pending") errors[column.id] = error;
    }
    for (const column of columns) {
      if (errors[column.id] || !CLIENT_VALIDATION) continue;
      const error = getColumnError(column.column, row as never, tableMetadata);
      if (error) errors[column.id] = error;
    }
    if (Object.keys(errors).length) result[rowIndex] = errors;
  }
  return result;
});

function errorOf(rowIndex: number, columnId: string): string | undefined {
  return (
    clientErrors.value[rowIndex]?.[columnId] ??
    serverErrors.value[rowIndex]?.[columnId]
  );
}

const errorList = computed(() => {
  const list: { rowIndex: number; column: string; message: string }[] = [];
  const rowIndexes = new Set([
    ...Object.keys(clientErrors.value),
    ...Object.keys(serverErrors.value),
  ]);
  for (const index of rowIndexes) {
    const rowIndex = Number(index);
    const errors = {
      ...serverErrors.value[rowIndex],
      ...clientErrors.value[rowIndex],
    };
    for (const [column, error] of Object.entries(errors)) {
      list.push({ rowIndex, column, message: error });
    }
  }
  return list.sort((a, b) => a.rowIndex - b.rowIndex);
});

function isReadonly(columnIndex: number, rowIndex: number): boolean {
  const column = columns[columnIndex]!;
  return column.kind === "complex" || (column.key && !isNew(rowIndex));
}

const gridColumns = computed(() => {
  version.value;
  serverErrors.value;
  return columns.map((column, columnIndex) => ({
    prop: column.id,
    name: `${column.label}${column.key ? " 🔑" : ""}${
      column.required ? " *" : ""
    }${column.refTarget ? " ⌕" : ""}`,
    size: column.kind === "complex" || column.kind === "refs" ? 220 : 150,
    ...(column.refTarget
      ? {
          editor: "ref",
          sheetColumn: column,
          lookup,
          usedValues: () => usedValues(column),
        }
      : {}),
    readonly: ({ rowIndex }: { rowIndex: number }) =>
      isReadonly(columnIndex, rowIndex),
    cellProperties: ({ rowIndex }: { rowIndex: number }) => {
      const error = errorOf(rowIndex, column.id);
      return {
        class: {
          "poc-changed": isChanged(rowIndex, column.id),
          "poc-invalid": !!error,
          "poc-readonly": isReadonly(columnIndex, rowIndex),
          "poc-pending":
            !!column.refTarget &&
            isChanged(rowIndex, column.id) &&
            refErrorOrPending(
              column,
              gridRows.value[rowIndex]?.[column.id] ?? ""
            ) === "pending",
        },
        title: error ?? "",
      };
    },
  }));
});

function onAfterEdit() {
  serverErrors.value = {};
  version.value++;
}

function showMessage(text: string, isError = false) {
  message.value = text;
  messageIsError.value = isError;
}

interface IRowVersion {
  updatedOn: string;
  updatedBy: string;
}

/**
 * Reads when each row was last changed, keyed by the text of its key.
 * Only for tables with a single, non-reference key column.
 */
async function fetchRowVersions(
  rows: JsonRow[]
): Promise<Record<string, IRowVersion>> {
  if (!keyColumn || keyColumn.kind === "ref" || rows.length === 0) return {};
  const keys = rows.map((row) => row[keyColumn.id]);
  const data = await fetchGraphql(
    schemaId,
    `query($keys:[String]){${tableId}(filter:{${keyColumn.id}:{equals:$keys}},limit:${keys.length}){${keyColumn.id} mg_updatedOn mg_updatedBy}}`,
    { keys }
  );
  return Object.fromEntries(
    (data[tableId] ?? []).map((row: JsonRow) => [
      String(row[keyColumn.id]),
      {
        updatedOn: String(row.mg_updatedOn),
        updatedBy: String(row.mg_updatedBy),
      },
    ])
  );
}

async function fetchVersions(rows: JsonRow[]): Promise<Record<string, string>> {
  const rowVersions = await fetchRowVersions(rows);
  return Object.fromEntries(
    Object.entries(rowVersions).map(([key, version]) => [
      key,
      version.updatedOn,
    ])
  );
}

/** Rows that someone else changed after this page loaded them. */
async function findConflicts(
  indexes: number[]
): Promise<Record<number, CellErrors>> {
  if (!keyColumn) return {};
  const existing = indexes.filter((index) => !isNew(index));
  const current = await fetchRowVersions(
    existing.map((index) => originals.value[index]!)
  );
  const conflicts: Record<number, CellErrors> = {};
  for (const index of existing) {
    const key = String(originals.value[index]![keyColumn.id]);
    const now = current[key];
    if (!now) {
      conflicts[index] = {
        [ROW_ERROR]: "This row was deleted by someone else.",
      };
    } else if (now.updatedOn !== versions.value[key]) {
      conflicts[index] = {
        [ROW_ERROR]: `Changed by ${now.updatedBy} at ${now.updatedOn}, after you loaded the page.`,
      };
    }
  }
  return conflicts;
}

async function load() {
  const start = performance.now();
  message.value = "";
  serverErrors.value = {};
  try {
    const params = new URLSearchParams({
      limit: String(PAGE_SIZE),
      offset: String(offset.value),
    });
    if (search.value) params.set("search", search.value);
    originals.value = await $fetch<JsonRow[]>(
      `/${schemaId}/api/json/${tableId}?${params}`,
      {
        baseURL: "/",
      }
    );
    originalTexts.value = originals.value.map(toTextRow);
    versions.value = await fetchVersions(originals.value);
    gridRows.value = originals.value.map(toTextRow);
    const searchArgument = search.value
      ? `(search:${JSON.stringify(search.value)})`
      : "";
    const data = await fetchGraphql(
      schemaId,
      `{${tableId}_agg${searchArgument}{count}}`,
      {}
    );
    count.value = data[`${tableId}_agg`].count;
  } catch (error) {
    showMessage(`Could not load the rows: ${(error as Error).message}`, true);
  }
  version.value++;
  loadMillis.value = Math.round(performance.now() - start);
}

function confirmDiscard(): boolean {
  return (
    changedRowIndexes.value.length === 0 ||
    window.confirm("You have changes that are not saved. Discard them?")
  );
}

function addRows(number: number) {
  gridRows.value = [
    ...gridRows.value,
    ...Array.from({ length: number }, emptyTextRow),
  ];
  version.value++;
}

function discard() {
  if (!confirmDiscard()) return;
  gridRows.value = originalTexts.value.map((row) => ({ ...row }));
  serverErrors.value = {};
  message.value = "";
  version.value++;
}

async function check() {
  await resolveChangedRefs();
  const indexes = changedRowIndexes.value;
  if (indexes.length === 0)
    return showMessage("There are no changes to check.");
  busy.value = true;
  try {
    const start = performance.now();
    const result = await $fetch<{
      errors: { row: number; column: string | null; message: string }[];
    }>(`/${schemaId}/api/json/${tableId}/_validate?mode=save`, {
      baseURL: "/",
      method: "POST",
      body: indexes.map((index) => toJsonRow(index).row),
    });
    const errors: Record<number, CellErrors> = {};
    for (const error of result.errors) {
      const rowIndex = indexes[error.row]!;
      errors[rowIndex] = {
        ...errors[rowIndex],
        [error.column ?? ROW_ERROR]: error.message.replace(
          /^Upsert into table '[^']+' failed: /,
          ""
        ),
      };
    }
    serverErrors.value = errors;
    const millis = Math.round(performance.now() - start);
    showMessage(
      result.errors.length
        ? `${result.errors.length} of ${indexes.length} changed rows have errors (checked in ${millis} ms). Nothing is saved.`
        : `All ${indexes.length} changed rows are valid (checked in ${millis} ms). Nothing is saved yet.`,
      result.errors.length > 0
    );
  } catch (error) {
    showMessage(
      `Could not check the changes: ${(error as Error).message}`,
      true
    );
  }
  busy.value = false;
}

async function save() {
  await resolveChangedRefs();
  const indexes = changedRowIndexes.value;
  if (indexes.length === 0) return showMessage("There are no changes to save.");
  if (Object.keys(clientErrors.value).length) {
    return showMessage("Fix the red cells first.", true);
  }
  busy.value = true;
  try {
    const conflicts = await findConflicts(indexes);
    if (Object.keys(conflicts).length) {
      serverErrors.value = conflicts;
      busy.value = false;
      return showMessage(
        `Nothing is saved: ${
          Object.keys(conflicts).length
        } rows were changed by someone else after you loaded them. Copy your changes, reload, and apply them again.`,
        true
      );
    }
    const result = await $fetch<{ message: string }>(
      `/${schemaId}/api/json/${tableId}`,
      {
        baseURL: "/",
        method: "PUT",
        body: indexes.map((index) => toJsonRow(index).row),
      }
    );
    await load();
    showMessage(`Saved: ${result.message}`);
  } catch (error) {
    const data = (error as { data?: { errors?: { message: string }[] } }).data;
    showMessage(
      `Nothing is saved: ${
        data?.errors?.[0]?.message ?? (error as Error).message
      }. Use Check to see every error.`,
      true
    );
  }
  busy.value = false;
}

watch(search, () => {
  if (!confirmDiscard()) return;
  offset.value = 0;
  load();
});

await load();

function goTo(newOffset: number) {
  if (!confirmDiscard()) return;
  offset.value = Math.max(0, newOffset);
  load();
}

const crumbs: Crumb[] = [
  { label: schemaId, url: `/${schemaId}` },
  {
    label: tableMetadata.label || tableMetadata.id,
    url: `/${schemaId}/${tableId}`,
  },
];
</script>

<template>
  <Container :wide="true">
    <PageHeader
      :title="`${tableMetadata.label ?? tableId} (sheet)`"
      align="left"
    >
      <template #prefix>
        <BreadCrumbs align="left" :crumbs="crumbs" current="sheet" />
      </template>
    </PageHeader>

    <div class="flex flex-wrap items-center gap-4 mb-4 text-title">
      <label class="flex items-center gap-2">
        Search
        <input
          v-model.lazy="search"
          class="border rounded px-2 py-1 text-black"
          type="search"
        />
      </label>
      <Button
        type="secondary"
        size="small"
        label="Previous"
        :disabled="offset === 0"
        @click="goTo(offset - PAGE_SIZE)"
      />
      <span>
        Rows {{ count === 0 ? 0 : offset + 1 }}–{{
          Math.min(offset + PAGE_SIZE, count)
        }}
        of {{ count }}
      </span>
      <Button
        type="secondary"
        size="small"
        label="Next"
        :disabled="offset + PAGE_SIZE >= count"
        @click="goTo(offset + PAGE_SIZE)"
      />
      <span class="text-body-sm">loaded in {{ loadMillis }} ms</span>
    </div>

    <div class="flex flex-wrap items-center gap-4 mb-4 text-title">
      <span id="poc-change-count"
        >{{ changedRowIndexes.length }} changed rows</span
      >
      <span v-if="pendingRefCells" class="text-body-sm"
        >looking up {{ pendingRefCells }} references…</span
      >
      <Button
        type="secondary"
        size="small"
        label="Add 20 rows"
        @click="addRows(20)"
      />
      <Button
        type="secondary"
        size="small"
        label="Discard changes"
        :disabled="busy"
        @click="discard"
      />
      <Button
        type="secondary"
        size="small"
        label="Check"
        :disabled="busy"
        @click="check"
      />
      <Button
        type="primary"
        size="small"
        label="Save"
        :disabled="busy"
        @click="save"
      />
    </div>

    <p
      v-if="message"
      id="poc-message"
      :class="messageIsError ? 'text-invalid' : 'text-valid'"
      class="mb-4"
    >
      {{ message }}
    </p>

    <div class="h-[60vh] bg-white rounded">
      <VGrid
        :source="gridRows"
        :columns="gridColumns"
        :range="true"
        :resize="true"
        :row-headers="true"
        :use-clipboard="true"
        :editors="editors"
        theme="compact"
        @afteredit="onAfterEdit"
      />
    </div>

    <ul v-if="errorList.length" id="poc-errors" class="mt-4 text-invalid">
      <li
        v-for="error in errorList.slice(0, 50)"
        :key="`${error.rowIndex}-${error.column}`"
      >
        Row {{ error.rowIndex + 1 }},
        {{ error.column === ROW_ERROR ? "whole row" : error.column }}:
        {{ error.message }}
      </li>
      <li v-if="errorList.length > 50">
        … and {{ errorList.length - 50 }} more
      </li>
    </ul>
  </Container>
</template>

<style>
revo-grid .poc-changed {
  background-color: #fff7d6;
}
revo-grid .poc-invalid {
  background-color: #fde2e2;
  box-shadow: inset 0 0 0 1px #d33;
}
revo-grid .poc-pending {
  font-style: italic;
  color: #777;
}
revo-grid .poc-readonly {
  color: #777;
}
</style>
