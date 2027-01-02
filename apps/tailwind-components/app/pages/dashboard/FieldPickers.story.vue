<script setup lang="ts">
import { onMounted, ref, watch } from "vue";
import type { IColumn } from "../../../../metadata-utils/src/types";
import type { NestedColumnMeta } from "../../../types/filters";
import Button from "../../components/Button.vue";
import DashboardFieldsSidebar from "../../components/dashboard/DashboardFieldsSidebar.vue";
import FilterPicker from "../../components/filter/Picker.vue";
import InputSelect from "../../components/input/Select.vue";
import fetchMetadata from "../../composables/fetchMetadata";
import fetchTableMetadata from "../../composables/fetchTableMetadata";
import {
  loadFields,
  type IFieldNode,
} from "../../utils/dashboard/dimensionNodes";
import { computeDefaultFilters } from "../../utils/filterUtils";

const schemaId = ref("catalogue-demo");
const tableId = ref("Collections");
const schemaIds = ref<string[]>([]);
const tableIds = ref<string[]>([]);
const columns = ref<IColumn[]>([]);
const error = ref("");
const pickerOpen = ref(false);
const selection = ref<Set<string>>(new Set());
const events = ref<string[]>([]);

const log = (text: string) => {
  events.value = [text, ...events.value].slice(0, 12);
};

async function loadSchemaIds() {
  const { data } = await $fetch<{ data: { _schemas: { id: string }[] } }>(
    "/graphql",
    { method: "POST", body: { query: "{ _schemas { id } }" } }
  );
  schemaIds.value = data._schemas.map((schema) => schema.id);
}

async function loadTables() {
  error.value = "";
  const metadata = await fetchMetadata(schemaId.value).catch(() => undefined);
  tableIds.value = metadata?.tables.map((table) => table.id) ?? [];
  if (!tableIds.value.includes(tableId.value)) {
    tableId.value = tableIds.value[0] ?? "";
  }
}

async function loadColumns() {
  if (!tableId.value) {
    columns.value = [];
    return;
  }
  const metadata = await fetchTableMetadata(
    schemaId.value,
    tableId.value
  ).catch((reason) => {
    error.value = `The table could not load: ${reason}`;
    return undefined;
  });
  columns.value = metadata?.columns ?? [];
  selection.value = new Set(computeDefaultFilters(columns.value));
}

const fieldsOf = (trail: IColumn[]) =>
  loadFields(schemaId.value, tableId.value, trail);

function onApply(ids: Set<string>, _nested: Map<string, NestedColumnMeta>) {
  selection.value = ids;
  log(`Customize filters applied: ${ids.size} selected`);
}

onMounted(async () => {
  await loadSchemaIds().catch(() => undefined);
  await loadTables();
  await loadColumns();
});
watch(schemaId, async () => {
  await loadTables();
  await loadColumns();
});
watch(tableId, loadColumns);
</script>

<template>
  <div class="flex flex-col gap-6">
    <div class="flex flex-wrap gap-4">
      <div class="flex flex-col gap-1">
        <label class="text-title-contrast" for="pickers-schema">schema</label>
        <InputSelect
          id="pickers-schema"
          class="w-56"
          :options="schemaIds"
          v-model="schemaId"
        />
      </div>
      <div class="flex flex-col gap-1">
        <label class="text-title-contrast" for="pickers-table">table</label>
        <InputSelect
          id="pickers-table"
          class="w-56"
          :options="tableIds"
          v-model="tableId"
        />
      </div>
    </div>
    <p v-if="error" class="text-invalid">{{ error }}</p>
    <div class="grid gap-8 lg:grid-cols-2">
      <section class="flex flex-col gap-3">
        <h3 class="text-heading-lg">Dashboard fields</h3>
        <DashboardFieldsSidebar
          :key="`${schemaId}/${tableId}`"
          :rootLabel="tableId"
          :load="fieldsOf"
          @add="(node: IFieldNode) => log(`add: ${node.dimension.label}`)"
          @dragStart="(node: IFieldNode) => log(`dragStart: ${node.dimension.label}`)"
          @dragEnd="log('dragEnd')"
        />
        <div>
          <h4 class="text-heading-md">Events</h4>
          <ul data-event-log class="text-body-sm text-record-value">
            <li v-for="(line, index) in events" :key="`${index}-${line}`">
              {{ line }}
            </li>
            <li v-if="events.length === 0" class="text-input-description">
              Nothing yet. Drag a field, or press its move icon.
            </li>
          </ul>
        </div>
      </section>
      <section class="flex flex-col gap-3">
        <h3 class="text-heading-lg">Filter dialogue</h3>
        <div>
          <Button
            type="outline"
            size="small"
            icon="filter"
            label="Customize"
            aria-label="Customize filters"
            :disabled="columns.length === 0"
            @click="pickerOpen = true"
          />
        </div>
        <div>
          <h4 class="text-heading-md">Selection after Apply</h4>
          <p data-selection class="text-body-sm text-record-value break-words">
            {{ [...selection].join(", ") || "Nothing selected" }}
          </p>
        </div>
        <FilterPicker
          v-model="pickerOpen"
          :columns="columns"
          :visibleFilterIds="selection"
          :schemaId="schemaId"
          :tableId="tableId"
          @apply="onApply"
        />
      </section>
    </div>
  </div>
</template>
