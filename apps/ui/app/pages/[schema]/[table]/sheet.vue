<script setup lang="ts">
import { computed, ref, watch } from "vue";
import { useRoute } from "#app/composables/router";
import { definePageMeta } from "#imports";
import { useHead } from "#app";
import VGrid from "@revolist/vue3-datagrid";
import fetchTableMetadata from "../../../../../tailwind-components/app/composables/fetchTableMetadata";
import fetchGraphql from "../../../../../tailwind-components/app/composables/fetchGraphql";
import Container from "../../../../../tailwind-components/app/components/Container.vue";
import PageHeader from "../../../../../tailwind-components/app/components/PageHeader.vue";
import BreadCrumbs from "../../../../../tailwind-components/app/components/BreadCrumbs.vue";
import Button from "../../../../../tailwind-components/app/components/Button.vue";
import type { Crumb } from "../../../../../tailwind-components/types/types";
import { sheetColumns, toCellText } from "../../../util/poc/sheetColumns";

definePageMeta({ layout: "wide" });

const route = useRoute();
const PAGE_SIZE = Number(route.query.pagesize) || 500;
const schemaId = route.params.schema as string;
const tableId = route.params.table as string;
useHead({ title: `${tableId} sheet - ${schemaId} - Molgenis` });

const tableMetadata = await fetchTableMetadata(schemaId, tableId);
const columns = sheetColumns(tableMetadata);

const rows = ref<Record<string, unknown>[]>([]);
const count = ref<number>(0);
const offset = ref<number>(0);
const search = ref<string>("");
const loadMillis = ref<number>(0);
const loadError = ref<string>("");
const renderedAt = ref<number>(0);

function onRendered() {
  renderedAt.value = Math.round(performance.now());
}

const gridColumns = computed(() =>
  columns.map((column) => ({
    prop: column.id,
    name: column.key ? `${column.label} 🔑` : column.label,
    size: column.kind === "complex" ? 220 : 150,
    readonly: true,
  }))
);

const gridSource = computed(() =>
  rows.value.map((row) =>
    Object.fromEntries(columns.map((column) => [column.id, toCellText(row[column.id])]))
  )
);

async function load() {
  const start = performance.now();
  loadError.value = "";
  try {
    const params = new URLSearchParams({
      limit: String(PAGE_SIZE),
      offset: String(offset.value),
    });
    if (search.value) params.set("search", search.value);
    rows.value = await $fetch<Record<string, unknown>[]>(
      `/${schemaId}/api/json/${tableId}?${params}`
    );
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
    loadError.value = `Could not load the rows: ${(error as Error).message}`;
  }
  loadMillis.value = Math.round(performance.now() - start);
}

watch(search, () => {
  offset.value = 0;
  load();
});

await load();

function goTo(newOffset: number) {
  offset.value = Math.max(0, newOffset);
  load();
}

const crumbs: Crumb[] = [
  { label: schemaId, url: `/${schemaId}` },
  { label: tableMetadata.label || tableMetadata.id, url: `/${schemaId}/${tableId}` },
];
</script>

<template>
  <Container :wide="true">
    <PageHeader :title="`${tableMetadata.label ?? tableId} (sheet)`" align="left">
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
        Rows {{ count === 0 ? 0 : offset + 1 }}–{{ Math.min(offset + PAGE_SIZE, count) }}
        of {{ count }}
      </span>
      <Button
        type="secondary"
        size="small"
        label="Next"
        :disabled="offset + PAGE_SIZE >= count"
        @click="goTo(offset + PAGE_SIZE)"
      />
      <span class="text-body-sm">loaded in {{ loadMillis }} ms, grid rendered at {{ renderedAt }} ms</span>
    </div>

    <p v-if="loadError" class="text-invalid mb-4">{{ loadError }}</p>

    <div class="h-[70vh] bg-white rounded">
      <VGrid
        :source="gridSource"
        :columns="gridColumns"
        :range="true"
        :resize="true"
        :row-headers="true"
        theme="compact"
        @aftergridrender="onRendered"
      />
    </div>
  </Container>
</template>
