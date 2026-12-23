<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, useId, watch } from "vue";
import type {
  IFilterCondition,
  IOntologyRespItem,
} from "../../../interfaces/types";
import type { IColumn } from "../../../../metadata-utils/src/types";
import type { IFilterValue } from "../../../../tailwind-components/types/filters";
import type { FacetRequest } from "../../../../tailwind-components/app/utils/facetLoader";
import type { CountedOption } from "../../../../tailwind-components/app/utils/fetchCounts";
import FilterTree from "../../../../tailwind-components/app/components/filter/Tree.vue";
import {
  addTermsWithoutResults,
  findMissingNames,
} from "../../utils/facetFilter";

const props = withDefaults(
  defineProps<{
    label: string;
    modelValue: IFilterCondition[];
    request: FacetRequest;
    loadFacet: (request: FacetRequest) => Promise<CountedOption[]>;
    loadTerms: (names: string[]) => Promise<IOntologyRespItem[]>;
    mobileDisplay?: boolean;
  }>(),
  {
    mobileDisplay: false,
  }
);

const emit = defineEmits<{
  "update:modelValue": [conditions: IFilterCondition[]];
}>();

const column: IColumn = {
  id: useId(),
  label: props.label,
  columnType: "ONTOLOGY_ARRAY",
};

const countedOptions = ref<CountedOption[]>([]);
const termsWithoutResults = ref<IOntologyRespItem[]>([]);
const isLoading = ref(true);
const hasError = ref(false);
let controller: AbortController | undefined;

const selectedNames = computed(() =>
  props.modelValue.map(({ name }) => name as string)
);

const filterValue = computed<IFilterValue | undefined>(() =>
  selectedNames.value.length > 0
    ? { operator: "equals", value: selectedNames.value }
    : undefined
);

const options = computed(() =>
  addTermsWithoutResults(
    countedOptions.value,
    termsWithoutResults.value,
    selectedNames.value
  )
);

async function loadOptions() {
  controller?.abort();
  const current = new AbortController();
  controller = current;
  isLoading.value = true;

  try {
    const loaded = await props.loadFacet({
      ...props.request,
      signal: current.signal,
    });
    if (current.signal.aborted) return;
    countedOptions.value = loaded;
    hasError.value = false;
    await loadTermsWithoutResults();
  } catch {
    if (!current.signal.aborted) hasError.value = true;
  } finally {
    if (controller === current) isLoading.value = false;
  }
}

async function loadTermsWithoutResults() {
  const missing = findMissingNames(countedOptions.value, selectedNames.value);
  if (missing.length === 0) return;
  try {
    termsWithoutResults.value = await props.loadTerms(missing);
  } catch {
    termsWithoutResults.value = missing.map((name) => ({ name }));
  }
}

function onSelect(value: IFilterValue | undefined) {
  const names = (value?.value ?? []) as string[];
  emit(
    "update:modelValue",
    names.map((name) => ({ name }))
  );
}

onMounted(loadOptions);
watch(() => JSON.stringify(props.request), loadOptions);
watch(selectedNames, () => {
  if (!isLoading.value && !hasError.value) loadTermsWithoutResults();
});
onBeforeUnmount(() => controller?.abort());
</script>

<template>
  <FilterTree
    :column="column"
    :options="options"
    :modelValue="filterValue"
    :loading="isLoading"
    :hasCountError="hasError"
    :inverted="mobileDisplay"
    @update:modelValue="onSelect"
  />
</template>
