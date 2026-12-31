<script setup lang="ts">
import { createReusableTemplate } from "@vueuse/core";
import { computed, nextTick, ref, watch } from "vue";
import type {
  IGridVariable,
  IGridFilters,
  IGridView,
  ICell,
} from "../../../types/variableGrid";
import { useFacetFilters } from "../../composables/variableGrid/useFacetFilters";
import {
  cellKey,
  exactNumber,
  formatNumber,
  isSearching,
} from "../../utils/variableGrid/rows";
import { useFullWidth } from "../../composables/variableGrid/useFullWidth";
import { useGridCounts } from "../../composables/variableGrid/useGridCounts";
import { useStickyPage } from "../../composables/variableGrid/useStickyPage";
import { useUpdateTimer } from "../../composables/variableGrid/useUpdateTimer";
import {
  cellsInScope,
  selectionSummary,
} from "../../utils/variableGrid/selection";
import {
  generatedShopFixture,
  smallShopFixture,
  type IShopFixture,
} from "../../utils/variableGrid/shopFixture";
import Button from "../../components/Button.vue";
import FilterSidebarContent from "../../components/filter/SidebarContent.vue";
import CountBadge from "../../components/label/CountBadge.vue";
import Checkbox from "../../components/input/Checkbox.vue";
import Select from "../../components/input/Select.vue";
import Modal from "../../components/Modal.vue";
import Sidebar from "../../components/Sidebar.vue";
import CartPanel from "../../components/variableGrid/CartPanel.vue";
import SearchBar from "../../components/variableGrid/SearchBar.vue";
import Table from "../../components/variableGrid/Table.vue";
import VariablePanel from "../../components/variableGrid/VariablePanel.vue";

const spec = `
## Features
- The Shop screen of the old webshop as a catalogue variable grid, on invented data and a fake count function
- Facets in a collapsible, sticky sidebar (a Filters panel below the lg breakpoint): sex, subpopulation, age group at a collection event, collection event picker, with info links
- The page scrolls; the column header, the heading stack and the names column stay in view while the grid scrolls sideways inside its own area
- Topics start collapsed, one main topic opens at a time, one level at a time; the next heading is pinned at the bottom and opens when clicked
- Per-block event header for selecting, "Other variables" groups, rows with label, name and a details button, counts on every heading
- Search from 3 characters with an exact toggle, hide variables without data (on by default), show selected only
- Cart panel grouped by topic with a count badge, variable panel, one panel open at a time
- Mock manager switch that shows "Add all variables"
- Switch to 37,000 variables in 26 collection events and read how long the last update took

## Test Checklist
- [ ] Every facet value changes the counts
- [ ] Tick a cell, a row, a column, a topic, a parent variable and all through the event headers
- [ ] The cart keeps hidden cells; Clear and Remove work
- [ ] Opening the cart closes the variable panel
- [ ] Scroll the page: header, heading stack and names column stay; scroll the grid sideways with the scrollbar, shift+wheel and a trackpad
- [ ] Tab through the facets, the grid and both panels in every theme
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

const selectedOnly = ref(false);
const selection = ref<ReadonlySet<string>>(new Set());
const search = ref("");
const exact = ref(false);
const showWithoutData = ref(false);
const fullWidth = ref(true);
const toggleHidden = () => {
  showWithoutData.value = !showWithoutData.value;
};
const collapsed = ref(false);
const showFiltersButton = ref<{ $el: HTMLElement } | null>(null);
const sidebarEl = ref<HTMLElement | null>(null);
watch(collapsed, async (isCollapsed) => {
  await nextTick();
  if (isCollapsed) showFiltersButton.value?.$el.focus();
  else
    sidebarEl.value
      ?.querySelector<HTMLElement>(
        "#filter-sidebar-content input, #filter-sidebar-content button, #filter-sidebar-content select"
      )
      ?.focus();
});
const manager = ref(false);
const open = ref<"variable" | "parent" | "cart" | "filters">();
const shownParent = ref<string>();
const viaParent = ref(false);
const subvariables = computed(() =>
  fixture.value.variables.filter(
    (v) => v.parentVariable?.name === shownParent.value
  )
);
const shownParentInfo = computed(() =>
  shownParent.value
    ? {
        name: shownParent.value,
        label: subvariables.value[0]?.parentVariable?.label,
      }
    : undefined
);
const grid = ref<InstanceType<typeof Table>>();
const pageEl = ref<HTMLElement>();
const { stickyTop } = useStickyPage(pageEl);
useFullWidth(pageEl, fullWidth);
const [DefineFilters, ReuseFilters] = createReusableTemplate();
const shown = ref<IGridVariable>();

const filters = computed<IGridFilters>(() => ({
  search: search.value,
  exact: exact.value,
  topicTree: fixture.value.topics,
  collectionEvents: facetState.value.selectedEvents.value,
  hideWithoutData: !showWithoutData.value,
  selectedOnly: selectedOnly.value ? selection.value : undefined,
}));
const cartSummary = computed(() =>
  selectionSummary(
    selection.value,
    fixture.value.variables,
    fixture.value.collectionEvents
  )
);
const cartCount = computed(() => cartSummary.value.cells);
const plural = (n: number, one: string, many: string) =>
  `${exactNumber(n)} ${n === 1 ? one : many}`;
const cartTitle = computed(
  () =>
    `${plural(cartCount.value, "selection", "selections")}: ${plural(
      cartSummary.value.variables.length,
      "variable",
      "variables"
    )} in ${plural(
      cartSummary.value.events.length,
      "collection event",
      "collection events"
    )}`
);
const cartBump = ref(0);
const cartDelta = ref(0);
const cartAnnouncement = ref("");
let cartDeltaTimer: ReturnType<typeof setTimeout> | undefined;
watch(cartCount, (now, before) => {
  const delta = now - before;
  if (delta === 0) return;
  cartBump.value++;
  cartDelta.value = delta;
  cartAnnouncement.value = `${exactNumber(Math.abs(delta))} ${
    delta > 0 ? "added to" : "removed from"
  } the cart, ${plural(now, "selection", "selections")}`;
  clearTimeout(cartDeltaTimer);
  cartDeltaTimer = setTimeout(() => (cartDelta.value = 0), 1200);
});
const searching = computed(() => isSearching(filters.value));
const activeFilterCount = computed(
  () =>
    facets.value.sex.length +
    facets.value.subpopulations.length +
    (facets.value.ageGroup?.groups.length ?? 0)
);

watch(large, () => {
  selection.value = new Set();
  selectedOnly.value = false;
  search.value = "";
  open.value = undefined;
});

const { ms, mark, settle } = useUpdateTimer();
watch(facets, mark, { flush: "sync" });
watch(counts, settle);
watch(
  [selection, search, exact, showWithoutData, selectedOnly],
  () => {
    mark();
    settle();
  },
  { flush: "sync" }
);

function openParent(parent: string) {
  shownParent.value = parent;
  shown.value = undefined;
  viaParent.value = false;
  open.value = "variable";
}
function openVariable(variable: IGridVariable) {
  shown.value = variable;
  viaParent.value = false;
  open.value = "variable";
}
function selectSubvariable(variable: IGridVariable) {
  shown.value = variable;
  viaParent.value = true;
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
    <section
      aria-labelledby="shop-prototype-controls"
      class="my-2 flex flex-wrap items-center gap-x-4 gap-y-1 text-title-contrast"
    >
      <h2 id="shop-prototype-controls" class="text-body-sm font-bold">
        Prototype controls
      </h2>
      <label class="flex cursor-pointer items-center gap-2">
        <Checkbox
          :modelValue="large"
          @update:modelValue="large = $event === true"
        />
        37,000 variables, 26 collection events
      </label>
      <label class="flex cursor-pointer items-center gap-2">
        <Checkbox
          :modelValue="fullWidth"
          @update:modelValue="fullWidth = $event === true"
        />
        Full width
      </label>
      <label class="flex cursor-pointer items-center gap-2">
        <Checkbox
          :modelValue="manager"
          @update:modelValue="manager = $event === true"
        />
        Manager (mock)
      </label>
    </section>

    <div
      ref="pageEl"
      class="flex items-start gap-2 max-lg:gap-0"
      :class="{ 'max-sm:-mx-20': !fullWidth }"
    >
      <DefineFilters>
        <FilterSidebarContent
          :filters="facetState.filters"
          :columns="facetState.columns"
          :customizable="false"
        >
          <template #column-title-suffix="{ column }">
            <Button
              v-if="FACET_LINKS[column.id]"
              type="inline"
              size="tiny"
              icon="info"
              :iconOnly="true"
              :href="FACET_LINKS[column.id]!"
              target="_blank"
              rel="noopener noreferrer"
              :label="`More about ${column.label} (opens in a new tab)`"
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
      </DefineFilters>
      <div
        ref="sidebarEl"
        class="sticky z-40 hidden shrink-0 items-start gap-4 overflow-y-auto overscroll-contain"
        :class="{ 'lg:flex': !collapsed }"
        :style="{
          top: `${stickyTop}px`,
          maxHeight: `calc(100vh - ${stickyTop}px)`,
        }"
      >
        <Sidebar
          v-model:collapsed="collapsed"
          :activeFilterCount="activeFilterCount"
        >
          <ReuseFilters />
        </Sidebar>
      </div>

      <div class="flex min-w-0 grow flex-col gap-2">
        <div class="flex flex-wrap items-center gap-2">
          <div class="min-w-48 grow basis-48">
            <SearchBar
              id="shop-search"
              v-model:search="search"
              v-model:exact="exact"
            />
          </div>
          <Button
            class="lg:hidden"
            type="outline"
            size="small"
            label="Filters"
            @click="open = 'filters'"
          />
          <Button
            v-if="collapsed"
            ref="showFiltersButton"
            class="max-lg:hidden order-first"
            type="outline"
            size="small"
            icon="filter"
            label="Show filters"
            @click="collapsed = false"
          />
          <Button
            v-if="manager && searching"
            type="outline"
            size="small"
            label="Add all variables"
            :disabled="!counts"
            @click="addAllVariables"
          />
          <Button
            size="small"
            icon="shopping-cart"
            label="Cart"
            aria-haspopup="dialog"
            :tooltip="cartTitle"
            @click="open = 'cart'"
          >
            <span class="relative inline-flex">
              <CountBadge
                :key="cartBump"
                :count="cartCount"
                :max="Infinity"
                label="selections in the cart"
                class="motion-safe:animate-[grid-cart-bump_400ms_ease-out]"
              />
              <span
                v-if="cartDelta"
                :key="`delta-${cartBump}`"
                aria-hidden="true"
                class="pointer-events-none absolute -top-9 right-0 rounded-full border border-button-primary bg-button-primary px-1.5 text-body-xs font-bold leading-5 text-button-primary motion-safe:animate-[grid-cart-delta_1200ms_ease-out_forwards]"
              >
                {{ cartDelta > 0 ? "+" : "−"
                }}{{ formatNumber(Math.abs(cartDelta)) }}
              </span>
            </span>
          </Button>
          <span class="sr-only" aria-live="polite">{{ cartAnnouncement }}</span>
        </div>
        <p v-if="error" role="alert" class="text-invalid">{{ error }}</p>
        <Table
          ref="grid"
          v-model="selection"
          :variables="fixture.variables"
          :filters="filters"
          :counts="counts"
          :loading="loading"
          :threshold="THRESHOLD"
          :stickyTop="stickyTop"
          :manager="manager"
          @variable-click="openVariable"
          @parent-click="openParent"
          @toggleHidden="toggleHidden"
          @showAll="selectedOnly = false"
          @clearSearch="search = ''"
        >
          <template #status>
            <span class="text-table-row opacity-70">
              Last update: {{ ms === undefined ? "none yet" : `${ms} ms` }}
            </span>
          </template>
          <template #headingEnd>
            <label class="flex cursor-pointer items-center gap-2">
              <Checkbox
                :modelValue="selectedOnly"
                @update:modelValue="selectedOnly = $event === true"
              />
              <span class="max-sm:hidden">Show selected only</span>
              <span class="sm:hidden">Selected only</span>
            </label>
          </template>
        </Table>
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
      :parent="shownParentInfo"
      :subvariables="subvariables"
      :backTo="viaParent ? shownParentInfo?.label ?? shownParent : undefined"
      @select="selectSubvariable"
      @back="shown = undefined"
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
      :filters="facetState.applied.value"
      @update:visible="open = $event ? 'cart' : undefined"
      @remove="removeFromCart"
      @clear="selection = new Set()"
    />
  </Story>
</template>

<style>
@keyframes grid-cart-bump {
  30% {
    transform: scale(1.35);
  }
}
@keyframes grid-cart-delta {
  from {
    opacity: 0;
    transform: translateY(0.5rem);
  }
  20% {
    opacity: 1;
    transform: translateY(0);
  }
  80% {
    opacity: 1;
  }
  to {
    opacity: 0;
    transform: translateY(-0.25rem);
  }
}
</style>
