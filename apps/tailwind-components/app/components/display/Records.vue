<script setup lang="ts">
import { computed, ref, useId, watch } from "vue";
import { useAsyncData } from "#app";
import type {
  IRow,
  ITableMetaData,
} from "../../../../metadata-utils/src/types";
import type { ColumnListDisplay } from "../../../../metadata-utils/src/types";
import {
  resolveDisplay,
  firstTemplate,
  titleOfColumns,
  type ITitle,
} from "../../utils/displayUtils";
import type { cellPayload } from "../../../types/types";
import type { IRecordThrough } from "../../../types/recordConfig";
import fetchTableData, {
  fetchNestedTableData,
} from "../../composables/fetchTableData";
import fetchTableMetadata from "../../composables/fetchTableMetadata";
import { keyColumns } from "../../utils/keyColumns";
import Button from "../Button.vue";
import Message from "../Message.vue";
import Pagination from "../Pagination.vue";
import RecordsTable from "./records/Table.vue";
import RecordsCards from "./records/Cards.vue";
import RecordsList from "./records/List.vue";
import RecordsLinks from "./records/Links.vue";
import RecordsBullets from "./records/Bullets.vue";

interface IRecords extends Partial<ITitle> {
  schemaId: string;
  tableId: string;
  display?: ColumnListDisplay;
  filter?: Record<string, unknown>;
  through?: IRecordThrough;
  pageSize?: number;
  linkTo?: (row: IRow, table: ITableMetaData) => string;
  rowClick?: (row: IRow) => void;
  showEmpty?: boolean;
}

const props = withDefaults(defineProps<IRecords>(), {
  display: "TABLE",
  pageSize: 10,
});

defineEmits<{
  (e: "valueClick", payload: cellPayload): void;
}>();

const currentPage = ref(1);

function assertNever(value: never): never {
  throw new Error(`Records: unhandled display "${value}"`);
}

const displayMeta = computed(() => {
  switch (props.display) {
    case "TABLE":
      return { paginated: true, batchSize: undefined };
    case "CARDS":
      return { paginated: true, batchSize: undefined };
    case "LIST":
      return { paginated: true, batchSize: undefined };
    case "LINKS":
      return { paginated: false, batchSize: 50 };
    case "BULLETS":
      return { paginated: false, batchSize: 20 };
    default:
      return assertNever(props.display);
  }
});

const queryKey = computed(() =>
  JSON.stringify([props.filter ?? null, props.through ?? null])
);

watch(
  () => [
    props.schemaId,
    props.tableId,
    queryKey.value,
    props.pageSize,
    props.display,
  ],
  () => {
    currentPage.value = 1;
  },
  // sync: must reset the page before useAsyncData's own key watcher refetches.
  { flush: "sync" }
);

let latestRequestId = 0;

function keyOrder(table?: ITableMetaData): Record<string, string> | undefined {
  const keys = table ? keyColumns(table) : [];
  return keys.length
    ? Object.fromEntries(keys.map((column) => [column.id, "ASC"]))
    : undefined;
}

function fetchRows(
  table: ITableMetaData,
  limit: number | undefined,
  offset: number
) {
  const options = {
    limit,
    offset,
    filter: props.filter,
    orderby: keyOrder(table),
    expandLevel: 1,
  };
  return props.through
    ? fetchNestedTableData(
        props.schemaId,
        props.tableId,
        props.through,
        options
      )
    : fetchTableData(props.schemaId, props.tableId, options);
}

// useId, not a random id: the key must match between server render and hydration.
const instanceId = useId();
const asyncDataKey = computed(
  () =>
    `records-${instanceId}-${props.schemaId}-${props.tableId}-${queryKey.value}-${props.display}-${currentPage.value}`
);

const { data, error } = useAsyncData(
  asyncDataKey,
  async () => {
    latestRequestId++;
    const table = await fetchTableMetadata(props.schemaId, props.tableId);
    const paginated = displayMeta.value.paginated;
    const limit = paginated ? props.pageSize : displayMeta.value.batchSize;
    const offset = paginated ? (currentPage.value - 1) * props.pageSize : 0;
    const response = await fetchRows(table, limit, offset);
    return {
      table,
      rows: response.rows,
      count: response.count,
    };
  },
  {
    watch: [
      () => props.schemaId,
      () => props.tableId,
      queryKey,
      () => props.pageSize,
      () => props.display,
      currentPage,
    ],
  }
);

const fetchedColumns = computed(() => data.value?.table.columns ?? []);

const title = computed<ITitle>(() => {
  const column = titleOfColumns(fetchedColumns.value);
  const table = data.value?.table;
  return {
    titleTemplate: firstTemplate([
      column?.titleTemplate,
      props.titleTemplate,
      table?.rowLabelTemplate,
    ]),
    titleHeader: column?.titleHeader ?? props.titleHeader ?? table?.label ?? "",
  };
});

const rowLink = computed(() => {
  const { linkTo } = props;
  const table = data.value?.table;
  return linkTo && table ? (row: IRow) => linkTo(row, table) : undefined;
});

const resolvedDisplay = computed(() => resolveDisplay(fetchedColumns.value));

const appendedRows = ref<IRow[]>([]);
const appendedCount = ref<number>();

watch(data, () => {
  appendedRows.value = [];
  appendedCount.value = undefined;
});

// Derived from data, not copied: the server renders after the fetch but runs no watchers.
const fetchedRows = computed(() => [
  ...(data.value?.rows ?? []),
  ...appendedRows.value,
]);
const fetchedCount = computed(
  () => appendedCount.value ?? data.value?.count ?? 0
);

const remaining = computed(() =>
  Math.max(fetchedCount.value - fetchedRows.value.length, 0)
);
const hasMore = computed(() => remaining.value > 0);

async function loadMore() {
  const batchSize = displayMeta.value.batchSize;
  if (batchSize === undefined) {
    return;
  }
  const requestId = ++latestRequestId;
  const offset = fetchedRows.value.length;
  const table = data.value?.table;
  if (!table) {
    return;
  }
  const response = await fetchRows(table, batchSize, offset);
  if (requestId !== latestRequestId) {
    return;
  }
  appendedRows.value = [...appendedRows.value, ...response.rows];
  appendedCount.value = response.count;
}

const totalPages = computed(() =>
  Math.max(1, Math.ceil(fetchedCount.value / props.pageSize))
);

const rangeText = computed(() => {
  if (fetchedCount.value === 0) {
    return "0";
  }
  const start = (currentPage.value - 1) * props.pageSize + 1;
  const end = Math.min(currentPage.value * props.pageSize, fetchedCount.value);
  return `${start} - ${end}`;
});

function onPageUpdate(page: number) {
  currentPage.value = page;
}
</script>

<template>
  <Message v-if="error" :id="`${instanceId}-error`" invalid>
    Could not load {{ tableId }}.
  </Message>
  <div v-else>
    <RecordsTable
      v-if="display === 'TABLE'"
      :rows="fetchedRows"
      :titleTemplate="title.titleTemplate"
      :titleHeader="title.titleHeader"
      :columns="resolvedDisplay.detailColumns"
      :linkTo="rowLink"
      :rowClick="rowClick"
      @valueClick="$emit('valueClick', $event)"
    />
    <RecordsCards
      v-else-if="display === 'CARDS'"
      :rows="fetchedRows"
      :titleTemplate="title.titleTemplate"
      :subtitleColumn="resolvedDisplay.subtitleColumn"
      :descriptionColumn="resolvedDisplay.descriptionColumn"
      :detailColumns="resolvedDisplay.detailColumns"
      :logoColumn="resolvedDisplay.logoColumn"
      :linkTo="rowLink"
      :rowClick="rowClick"
      @valueClick="$emit('valueClick', $event)"
    />
    <RecordsList
      v-else-if="display === 'LIST'"
      :rows="fetchedRows"
      :titleTemplate="title.titleTemplate"
      :subtitleColumn="resolvedDisplay.subtitleColumn"
      :descriptionColumn="resolvedDisplay.descriptionColumn"
      :detailColumns="resolvedDisplay.detailColumns"
      :logoColumn="resolvedDisplay.logoColumn"
      :linkTo="rowLink"
      :rowClick="rowClick"
      @valueClick="$emit('valueClick', $event)"
      :showEmpty="showEmpty"
    />
    <RecordsLinks
      v-else-if="display === 'LINKS'"
      :rows="fetchedRows"
      :titleTemplate="title.titleTemplate"
      :linkTo="rowLink"
      :rowClick="rowClick"
      :navLabel="tableId"
    />
    <RecordsBullets
      v-else-if="display === 'BULLETS'"
      :rows="fetchedRows"
      :titleTemplate="title.titleTemplate"
      :linkTo="rowLink"
      :rowClick="rowClick"
      :navLabel="tableId"
    />

    <Pagination
      v-if="displayMeta.paginated && totalPages > 1"
      :currentPage="currentPage"
      :totalPages="totalPages"
      class="pt-5 pb-[30px]"
      @update="onPageUpdate"
    />
    <Button v-else-if="hasMore" type="text" size="small" @click="loadMore">
      Load more ({{ remaining }})
    </Button>

    <p
      v-if="displayMeta.paginated && totalPages > 1"
      class="text-center text-pagination"
    >
      {{ rangeText }} of {{ fetchedCount }}
    </p>
  </div>
</template>
