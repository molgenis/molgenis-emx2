<script setup lang="ts">
import { createReusableTemplate } from "@vueuse/core";
import { computed, ref, watch } from "vue";
import type {
  IGridVariable,
  IGridFilters,
  IGridView,
  ICell,
} from "../../../types/variableGrid";
import { useFacetFilters } from "../../composables/useFacetFilters";
import { useGridCounts } from "../../composables/useGridCounts";
import { useUpdateTimer } from "../../composables/useUpdateTimer";
import { cellKey } from "../../utils/variableGrid/cellKey";
import { cellsInScope } from "../../utils/variableGrid/selection";
import {
  generatedShopFixture,
  smallShopFixture,
  type IShopFixture,
} from "../../utils/variableGrid/shopFixture";
import { topicsToTreeNodes } from "../../utils/variableGrid/topicNodes";
import Button from "../../components/Button.vue";
import FilterSidebarContent from "../../components/filter/SidebarContent.vue";
import InfoLink from "../../components/InfoLink.vue";
import Checkbox from "../../components/input/Checkbox.vue";
import Select from "../../components/input/Select.vue";
import Tree from "../../components/input/Tree.vue";
import Modal from "../../components/Modal.vue";
import Sidebar from "../../components/Sidebar.vue";
import CartButton from "../../components/variableGrid/CartButton.vue";
import CartPanel from "../../components/variableGrid/CartPanel.vue";
import SearchBar from "../../components/variableGrid/SearchBar.vue";
import Table from "../../components/variableGrid/Table.vue";
import VariablePanel from "../../components/variableGrid/VariablePanel.vue";

const spec = `
## Features
- The Shop screen of the old webshop as a catalogue variable grid, on invented data and a fake count function
- Facets: sex, subpopulation, age group at a collection event, collection event picker, with info links and sidebar collapse
- Topic navigation from the keywords (opens and scrolls to a topic, no filter), search from 3 characters with an exact toggle, hide variables without data (on by default)
- Grid with counts, "<15" below the threshold, total participants, collapsible variable sets
- Cart panel grouped by topic with a count badge, variable panel, one panel open at a time
- Mock manager switch that shows "Add all variables"
- Switch to 37,000 variables in 26 collection events and read how long the last update took

## Test Checklist
- [ ] Every facet value changes the counts
- [ ] Tick a cell, a row, a column, a topic, a variable set and all
- [ ] The cart keeps hidden cells; Clear and Remove work
- [ ] Opening the cart closes the variable panel
- [ ] Tab through the facets, the tree, the grid and both panels in every theme
- [ ] 37,000 variables: the update readout stays under 200 ms for ticking a cell and changing a facet
`;

const THRESHOLD = 15;
const FACET_LINKS: Record<string, string> = {
  sex: "https://example.org/facets/sex",
  subpopulations: "https://example.org/facets/subpopulation",
  ageGroup: "https://example.org/facets/age-group",
};

const small = smallShopFixture(THRESHOLD);
let generated: IShopFixture | undefined;

const large = ref(false);
const fixture = computed(() => {
  if (!large.value) return small;
  generated ??= generatedShopFixture(THRESHOLD);
  return generated;
});

function facetsOf(f: IShopFixture) {
  return useFacetFilters({
    sex: f.sex,
    subpopulations: f.subpopulations,
    ageGroups: f.ageGroups,
    collectionEvents: f.collectionEvents,
    ageGroupEvents: f.ageGroupEvents,
  });
}
const smallFacets = facetsOf(small);
let generatedFacets: ReturnType<typeof facetsOf> | undefined;
const facetState = computed(() => {
  if (!large.value) return smallFacets;
  generatedFacets ??= facetsOf(fixture.value);
  return generatedFacets;
});
const facets = computed(() => facetState.value.facets.value);
const ageAt = computed({
  get: () => facetState.value.ageAt.value,
  set: (value: string) => (facetState.value.ageAt.value = value),
});

const { counts, loading, error } = useGridCounts(
  computed(() => fixture.value.countFunction),
  facets
);

const selection = ref<ReadonlySet<string>>(new Set());
const search = ref("");
const exact = ref(false);
const hideWithoutData = ref(true);
const collapsed = ref(false);
const manager = ref(false);
const open = ref<"variable" | "cart" | "filters">();
const grid = ref<InstanceType<typeof Table>>();
const topicsOpen = ref(false);
function goToTopic(name: string) {
  topicsOpen.value = false;
  grid.value?.goToTopic(name);
}
const [DefineFilters, ReuseFilters] = createReusableTemplate();
const shown = ref<IGridVariable>();

const filters = computed<IGridFilters>(() => ({
  search: search.value,
  exact: exact.value,
  topicTree: fixture.value.topics,
  collectionEvents: facetState.value.selectedEvents.value,
  hideWithoutData: hideWithoutData.value,
}));
const topicNodes = computed(() => topicsToTreeNodes(fixture.value.topics));
const activeFilterCount = computed(
  () =>
    facets.value.sex.length +
    facets.value.subpopulations.length +
    (facets.value.ageGroup?.groups.length ?? 0)
);

watch(large, () => {
  selection.value = new Set();
  search.value = "";
  open.value = undefined;
});

const { ms, mark, settle } = useUpdateTimer();
watch(facets, mark, { flush: "sync" });
watch(counts, settle);
watch(
  [selection, search, exact, hideWithoutData],
  () => {
    mark();
    settle();
  },
  { flush: "sync" }
);

function openVariable(variable: IGridVariable) {
  shown.value = variable;
  open.value = "variable";
}
function removeFromCart(removed: ICell[]) {
  const keys = new Set(removed.map(cellKey));
  selection.value = new Set([...selection.value].filter((k) => !keys.has(k)));
}
function addAllVariables() {
  if (!counts.value) return;
  const view: IGridView = {
    variables: fixture.value.variables,
    topics: fixture.value.topics,
    collectionEvents: fixture.value.collectionEvents,
    visibleVariables: new Set(),
    visibleCollectionEvents: new Set(),
    counts: counts.value,
  };
  selection.value = new Set([
    ...selection.value,
    ...cellsInScope({ kind: "everything" }, view).map(cellKey),
  ]);
}
</script>

<template>
  <Story title="VariableGridShop" :spec="spec">
    <div class="my-4 flex flex-wrap items-center gap-6 text-title-contrast">
      <label class="flex cursor-pointer items-center gap-2">
        <Checkbox
          :modelValue="large"
          @update:modelValue="large = $event === true"
        />
        37,000 variables, 26 collection events
      </label>
      <label class="flex cursor-pointer items-center gap-2">
        <Checkbox
          :modelValue="manager"
          @update:modelValue="manager = $event === true"
        />
        Manager (mock)
      </label>
      <p role="status" aria-live="polite">
        Last update:
        {{ ms === undefined ? "none yet" : `${ms} ms` }}
      </p>
    </div>

    <div class="flex items-start gap-6 max-lg:gap-0">
      <DefineFilters>
        <FilterSidebarContent
          :filters="facetState.filters"
          :columns="facetState.columns"
          :customizable="false"
        >
          <template #column-title-suffix="{ column }">
            <InfoLink
              v-if="FACET_LINKS[column.id]"
              :href="FACET_LINKS[column.id]!"
              :label="`More about ${column.label}`"
            />
          </template>
          <template #column-extra="{ column }">
            <template v-if="column.id === 'ageGroup'">
              <label for="shop-age-at" class="mt-3 block text-body-sm">
                Age at collection event
              </label>
              <Select
                id="shop-age-at"
                v-model="ageAt"
                :options="fixture.ageGroupEvents"
              />
            </template>
          </template>
        </FilterSidebarContent>
        <div class="flex flex-col gap-4 p-5">
          <label class="flex cursor-pointer items-center gap-2 text-body-sm">
            <Checkbox
              :modelValue="hideWithoutData"
              @update:modelValue="hideWithoutData = $event === true"
            />
            Hide variables without data
          </label>
        </div>
      </DefineFilters>
      <div class="hidden lg:block">
        <Sidebar
          v-model:collapsed="collapsed"
          :activeFilterCount="activeFilterCount"
        >
          <ReuseFilters />
        </Sidebar>
      </div>

      <div class="flex min-w-0 grow flex-col gap-4">
        <div class="flex items-center gap-4">
          <SearchBar
            id="shop-search"
            v-model:search="search"
            v-model:exact="exact"
            class="grow"
          />
          <Button
            v-if="manager"
            type="outline"
            size="small"
            label="Add all variables"
            :disabled="!counts"
            @click="addAllVariables"
          />
          <Button
            class="lg:hidden"
            type="outline"
            size="small"
            label="Filters"
            @click="open = 'filters'"
          />
          <CartButton :count="selection.size" @click="open = 'cart'" />
        </div>
        <p v-if="error" role="alert" class="text-invalid">{{ error }}</p>
        <details
          :open="topicsOpen"
          class="text-title-contrast"
          @toggle="topicsOpen = ($event.target as HTMLDetailsElement).open"
        >
          <summary class="cursor-pointer">Go to topic</summary>
          <div class="max-h-64 overflow-auto p-2">
            <Tree
              id="shop-topics"
              :key="String(large)"
              :modelValue="[]"
              :nodes="topicNodes"
              :searchable="false"
              navigation
              @nodeClick="goToTopic"
            />
          </div>
        </details>
        <Table
          ref="grid"
          v-model="selection"
          :variables="fixture.variables"
          :filters="filters"
          :counts="counts"
          :loading="loading"
          :threshold="THRESHOLD"
          @variable-click="openVariable"
        />
      </div>
    </div>

    <Modal
      :visible="open === 'filters'"
      type="left"
      title="Filters"
      @update:visible="open = $event ? 'filters' : undefined"
    >
      <ReuseFilters />
    </Modal>
    <VariablePanel
      :visible="open === 'variable'"
      :variable="shown"
      :variableUrl="
        shown &&
        `https://example.org/variables/${shown.table.name}/${shown.name}`
      "
      @update:visible="open = $event ? 'variable' : undefined"
    />
    <CartPanel
      :visible="open === 'cart'"
      :selection="selection"
      :variables="fixture.variables"
      :topics="fixture.topics"
      :collectionEvents="fixture.collectionEvents"
      @update:visible="open = $event ? 'cart' : undefined"
      @remove="removeFromCart"
      @clear="selection = new Set()"
    />
  </Story>
</template>
