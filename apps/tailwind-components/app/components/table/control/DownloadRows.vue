<script setup lang="ts">
import { computed, ref, watch } from "vue";
import { withBasePath } from "../../../../../metadata-utils/src/basePath";
import ModalContentContainer from "../../ModalContentContainer.vue";
import Field from "../../Field.vue";
import Button from "../../Button.vue";
import type { UseFilters } from "../../../../types/filters";
import type {
  columnValue,
  IColumn,
} from "../../../../../metadata-utils/src/types";
import { useDownloadColumns } from "../../../composables/useDownloadColumns";
import { buildDownloadFilter } from "../../../utils/buildDownloadFilter";
const props = withDefaults(
  defineProps<{
    schemaId: string;
    tableId: string;
    filters: UseFilters | null;
    columns?: IColumn[];
    visibleColumns?: IColumn[];
    selectedRowKeys?: Record<string, columnValue>[];
  }>(),
  {
    columns: () => [],
    visibleColumns: () => [],
    selectedRowKeys: () => [],
  }
);

type apiTypes = "csv" | "zip" | "excel" | "jsonld" | "ttl";

const downloadHref = defineModel<string>("downloadHref");
const selectedType = ref<apiTypes>("csv");
const activeGqlFilter = computed(() => props.filters?.gqlFilter.value ?? {});
const isFilterInclusionEnabled = computed(
  () => Object.keys(activeGqlFilter.value).length > 0 && isFilteredApiType.value
);
const applyFilterToDownload = ref(true);
const applyColumnSelectionToDownload = ref(true);
const applyRowSelectionToDownload = ref(true);

const isFilteredApiType = computed(() =>
  ["csv", "excel"].includes(selectedType.value)
);

const { isColumnSelectionActive, appendColumnsParam } = useDownloadColumns(
  computed(() => props.columns),
  computed(() => props.visibleColumns)
);
const isColumnFilterActive = computed(
  () => isColumnSelectionActive.value && isFilteredApiType.value
);
const isRowSelectionActive = computed(
  () => props.selectedRowKeys.length > 0 && isFilteredApiType.value
);

const href = computed(() => {
  const queryParams = new URLSearchParams();
  const filter = buildDownloadFilter(
    isFilterInclusionEnabled.value && applyFilterToDownload.value
      ? activeGqlFilter.value
      : undefined,
    isRowSelectionActive.value && applyRowSelectionToDownload.value
      ? props.selectedRowKeys
      : undefined
  );
  if (filter) {
    queryParams.append("filter", JSON.stringify(filter));
  }
  if (isColumnFilterActive.value && applyColumnSelectionToDownload.value) {
    appendColumnsParam(queryParams);
  }
  return withBasePath(
    `/${props.schemaId}/api/${selectedType.value}/${props.tableId}${
      queryParams.size > 0 ? "?" : ""
    }${queryParams.toString()}`
  );
});

const isCopied = ref(false);

async function copyDownloadLink() {
  await navigator.clipboard.writeText(
    new URL(href.value, window.location.origin).href
  );
  isCopied.value = true;
  setTimeout(() => (isCopied.value = false), 3000);
}

watch(
  href,
  (newHref) => {
    downloadHref.value = newHref;
  },
  { immediate: true }
);
</script>
<template>
  <ModalContentContainer class="flex-1 flex flex-col gap-8">
    <div id="download-format">
      <Field
        id="download-radio-input-group"
        label="Download format"
        v-model="selectedType"
        type="RADIO"
        :options="[
          { value: 'csv', label: 'CSV' },
          { value: 'excel', label: 'Excel' },
          { value: 'zip', label: 'Zip' },
          { value: 'jsonld', label: 'JSON LD' },
          { value: 'ttl', label: 'TTL' },
        ]"
      />
    </div>

    <fieldset id="download-options" class="flex flex-col gap-4">
      <legend class="sr-only">Download options</legend>
      <Field
        v-if="isRowSelectionActive"
        id="apply-row-selection-to-download-boolean-input"
        label="Selected rows"
        description="If enabled, only the rows currently selected in the table will be included in the download."
        v-model="applyRowSelectionToDownload"
        type="BOOL"
        align="horizontal"
        :showClearButton="false"
      />
      <Field
        v-if="isFilterInclusionEnabled"
        id="apply-filter-to-download-boolean-input"
        label="Filters"
        description="If enabled, the active filters and search term will be applied to the download."
        v-model="applyFilterToDownload"
        type="BOOL"
        align="horizontal"
        :showClearButton="false"
      />

      <Field
        v-if="isColumnFilterActive"
        id="apply-column-selection-to-download-boolean-input"
        label="Column selection"
        description="If enabled, only the columns currently visible in the table will be included in the download."
        v-model="applyColumnSelectionToDownload"
        type="BOOL"
        align="horizontal"
        :showClearButton="false"
      />
    </fieldset>

    <div id="download-link" class="mt-auto">
      <span id="download-link-label" class="text-title-contrast font-bold">
        Download link
      </span>
      <div
        class="flex items-center gap-1 w-full h-input pl-3 pr-1 rounded-alt text-input"
      >
        <a
          :href="downloadHref"
          :title="downloadHref"
          aria-labelledby="download-link-label"
          target="_blank"
          class="flex-1 truncate min-w-0 text-link hover:underline"
        >
          {{ downloadHref }}
        </a>
        <Button
          id="download-link-copy-button"
          class="shrink-0"
          type="inline"
          :icon-only="true"
          :icon="isCopied ? 'check' : 'content-copy'"
          :label="isCopied ? 'Copied' : 'Copy download link'"
          @click="copyDownloadLink"
        />
      </div>
    </div>
  </ModalContentContainer>
</template>
