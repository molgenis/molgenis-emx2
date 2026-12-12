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
import { groupCart } from "../../utils/variableGrid/groupCart";
import {
  selectionSummary,
  summaryLine,
} from "../../utils/variableGrid/selectionSummary";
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
import SelectionSummary from "../../components/variableGrid/SelectionSummary.vue";
import SearchBar from "../../components/variableGrid/SearchBar.vue";
import Table from "../../components/variableGrid/Table.vue";
import VariablePanel from "../../components/variableGrid/VariablePanel.vue";

const spec = `
## Features
- The Shop screen with three ways to keep the cart in view while building it, chosen with the proposal switch
- A: a "Show selected only" switch above the grid, with a summary and two chip lists (variables, collection events) above it
- B: a narrow cart column beside the grid, always visible, with totals, variables by topic, collection events and a disabled Request button
- C: a one line summary bar that opens the cart panel, plus the A switch
- A separate switch makes the search also match topic names, opening a matching topic with all its variables
- Hint "Type at least 3 characters" under the search box while it holds 1 or 2 characters
- Switch to 37,000 variables in 26 collection events and read how long the last update took

## Test Checklist
- [ ] A: tick cells, switch on selected only, untick a cell and its row leaves the grid
- [ ] A: lists above the grid show labels and event names, long lists end in +N more that expands
- [ ] B: the column stays in view, totals and lists follow every tick
- [ ] C: the bar opens the cart panel; the A switch works here too
- [ ] Topic names switch: search "lifestyle" or a topic name and see that topic open with all its variables
- [ ] Type 1 or 2 characters and read the hint
- [ ] 37,000 variables with 500 selected cells: switch and summary update stay under 200 ms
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
const selectedTopics = ref<string[]>([]);
const collapsed = ref(false);
const manager = ref(false);
const open = ref<"variable" | "cart" | "filters">();
const [DefineFilters, ReuseFilters] = createReusableTemplate();
const shown = ref<IGridVariable>();

const PROPOSALS = [
  "A: selected only switch",
  "B: cart column",
  "C: summary bar",
];
const proposal = ref(PROPOSALS[0]!);
const selectedOnly = ref(false);
const matchTopics = ref(false);
const column = computed(() => proposal.value === PROPOSALS[1]);
const bar = computed(() => proposal.value === PROPOSALS[2]);
const summary = computed(() =>
  selectionSummary(
    selection.value,
    fixture.value.variables,
    fixture.value.collectionEvents
  )
);
const groups = computed(() =>
  column.value
    ? groupCart(
        selection.value,
        fixture.value.variables,
        fixture.value.topics,
        fixture.value.collectionEvents
      )
    : []
);
watch(proposal, () => (selectedOnly.value = false));

const filters = computed<IGridFilters>(() => ({
  matchTopics: matchTopics.value,
  selectedOnly:
    selectedOnly.value && !column.value ? selection.value : undefined,
  search: search.value,
  exact: exact.value,
  topics: selectedTopics.value,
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
  selectedTopics.value = [];
  search.value = "";
  open.value = undefined;
});

const { ms, mark, settle } = useUpdateTimer();
watch(facets, mark, { flush: "sync" });
watch(counts, settle);
watch(
  [
    selection,
    search,
    exact,
    hideWithoutData,
    selectedTopics,
    selectedOnly,
    matchTopics,
  ],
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
  <Story title="VariableGridCartView" :spec="spec">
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
      <div class="flex items-center gap-2">
        <label for="cartview-proposal">Proposal</label>
        <Select
          id="cartview-proposal"
          v-model="proposal"
          :options="PROPOSALS"
        />
      </div>
      <label class="flex cursor-pointer items-center gap-2">
        <Checkbox
          :modelValue="matchTopics"
          @update:modelValue="matchTopics = $event === true"
        />
        Search also matches topic names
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
          <Tree
            id="shop-topics"
            :key="String(large)"
            v-model="selectedTopics"
            :nodes="topicNodes"
            :emitSelectedChildren="false"
            :searchable="false"
          />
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
        <div
          v-if="bar"
          class="flex items-center justify-between gap-4 border border-theme bg-content px-4 py-2 text-title-contrast"
        >
          <span data-summary-bar>{{ summaryLine(summary) }}</span>
          <Button
            type="outline"
            size="small"
            label="View cart"
            @click="open = 'cart'"
          />
        </div>
        <template v-if="!column">
          <label
            class="flex cursor-pointer items-center gap-2 text-title-contrast"
          >
            <Checkbox
              :modelValue="selectedOnly"
              @update:modelValue="selectedOnly = $event === true"
            />
            Show selected only
          </label>
          <SelectionSummary
            v-if="!bar"
            :selection="selection"
            :variables="fixture.variables"
            :collectionEvents="fixture.collectionEvents"
          />
        </template>
        <Table
          v-model="selection"
          :variables="fixture.variables"
          :filters="filters"
          :counts="counts"
          :loading="loading"
          :threshold="THRESHOLD"
          @variable-click="openVariable"
        />
      </div>

      <aside
        v-if="column"
        aria-label="Cart"
        class="sticky top-4 hidden max-h-[80vh] w-72 shrink-0 flex-col gap-3 overflow-auto lg:flex border border-theme bg-content p-4 text-title-contrast"
      >
        <h2 class="font-display text-heading-xl text-record-heading">Cart</h2>
        <p class="font-bold" role="status" aria-live="polite">
          {{ summaryLine(summary) }}
        </p>
        <p v-if="summary.cells === 0" class="text-body-sm">
          Nothing selected yet.
        </p>
        <template v-else>
          <div v-for="group in groups" :key="group.topic ?? ''">
            <h3 class="text-body-sm font-bold">
              {{ group.topic ?? "No topic" }}
            </h3>
            <ul class="flex flex-wrap gap-1">
              <li
                v-for="entry in group.variables"
                :key="entry.variable.table + entry.variable.name"
                class="rounded-full border border-filter-divider px-2 py-0.5 text-body-sm"
              >
                {{ entry.variable.name }}
              </li>
            </ul>
          </div>
          <div>
            <h3 class="text-body-sm font-bold">Collection events</h3>
            <ul class="flex flex-wrap gap-1">
              <li
                v-for="event in summary.events"
                :key="event"
                class="rounded-full border border-filter-divider px-2 py-0.5 text-body-sm"
              >
                {{ event }}
              </li>
            </ul>
          </div>
        </template>
        <Button label="Sign in to request" :disabled="true" />
      </aside>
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
