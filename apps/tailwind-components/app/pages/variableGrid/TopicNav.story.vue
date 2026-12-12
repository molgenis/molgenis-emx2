<script setup lang="ts">
import { createReusableTemplate } from "@vueuse/core";
import { computed, onBeforeUnmount, onMounted, ref, watch } from "vue";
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
import {
  modeAfterSearch,
  type GridMode,
} from "../../utils/variableGrid/searchMode";
import {
  selectionSummary,
  summaryLine,
} from "../../utils/variableGrid/selectionSummary";
import { rootOf, topicPath } from "../../utils/variableGrid/topicNavigation";
import { topicsToTreeNodes } from "../../utils/variableGrid/topicNodes";
import BaseIcon from "../../components/BaseIcon.vue";
import Button from "../../components/Button.vue";
import ButtonBar from "../../components/ButtonBar.vue";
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
- Three proposals for navigating topics while the grid scrolls with the page, chosen with the proposal switch (P3 is the default)
- All: the column header and the names column stick, one main topic is open at a time with all its subtopics
- P3: the topic headings stick as a stack under the column header (main topic, subtopic, sub-subtopic), each with a chevron and a menu of its siblings; the next heading is pinned at the bottom of the screen and opens when clicked; Collapse all / Expand all at the right end of the stuck main topic bar; the left rail shows the whole topic tree with the topic in view marked; variables are never indented
- P1: a band "Main topic > Subtopic" with a menu per part, and a sticky footer with "Next" buttons
- P2: P1 plus a topic rail left of the grid
- Search opens every topic with a match

## Test Checklist
- [ ] Scroll: the header, the heading stack and the names column stay in view
- [ ] P3: the stack follows the scroll, a menu jumps to a sibling, the bottom heading jumps to the next one
- [ ] P3: the left drawer lists the main topics and marks the one in view
- [ ] P1 and P2 still work for comparison
- [ ] 37,000 variables: scrolling stays smooth, a jump takes under 200 ms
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
const selectedOnly = ref(false);
const topicHeader = ref(true);
const mode = ref<GridMode>("browse");
watch(search, (next, before) => {
  mode.value = modeAfterSearch(before, next, mode.value);
});
const collapsed = ref(false);
const manager = ref(false);
const open = ref<"variable" | "cart" | "filters" | "topics">();
const grid = ref<InstanceType<typeof Table>>();
const PROPOSALS = [
  "P3: sticky heading stack",
  "P1: breadcrumb and footer",
  "P2: P1 and topic rail",
];
const proposal = ref(PROPOSALS[0]!);
const stackBar = computed(() => proposal.value === PROPOSALS[0]);
const rail = computed(() => proposal.value === PROPOSALS[2]);
const topicsCollapsed = ref(false);
watch(
  proposal,
  () => {
    collapsed.value = stackBar.value || rail.value;
    topicsCollapsed.value = false;
  },
  { immediate: true }
);
const treeNodes = computed(() => topicsToTreeNodes(fixture.value.topics));
const railOpen = computed(() =>
  view.value.topic ? topicPath(view.value.topic, fixture.value.topics) : []
);
interface ITopicView {
  topic?: string;
  main?: string;
  sub?: string;
  nextSub?: string;
  nextMain?: string;
}
const view = ref<ITopicView>({});
const pageEl = ref<HTMLElement>();
const stickyTop = ref(0);
const released: [HTMLElement, string][] = [];
onMounted(() => {
  stickyTop.value =
    document.querySelector<HTMLElement>("nav.fixed")?.offsetHeight ?? 0;
  for (
    let el = pageEl.value?.parentElement;
    el && el !== document.body;
    el = el.parentElement
  ) {
    const { overflowX, overflowY } = getComputedStyle(el);
    if (/auto|scroll|clip/.test(overflowX + overflowY)) {
      released.push([el, el.style.overflow]);
      el.style.overflow = "visible";
    }
  }
});
onBeforeUnmount(() =>
  released.forEach(([el, value]) => (el.style.overflow = value))
);
function goToTopic(name: string) {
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
  selectedOnly: selectedOnly.value ? selection.value : undefined,
}));
const railNodes = computed(() =>
  topicsToTreeNodes(
    fixture.value.topics.filter(
      (t) =>
        !t.parent || rootOf(t.name, fixture.value.topics) === view.value.main
    )
  )
);
const cartLine = computed(() =>
  summaryLine(
    selectionSummary(
      selection.value,
      fixture.value.variables,
      fixture.value.collectionEvents
    )
  )
);
const activeFilterCount = computed(
  () =>
    facets.value.sex.length +
    facets.value.subpopulations.length +
    (facets.value.ageGroup?.groups.length ?? 0)
);

watch(large, () => {
  selection.value = new Set();
  selectedOnly.value = false;
  mode.value = "browse";
  search.value = "";
  open.value = undefined;
});

const { ms, mark, settle } = useUpdateTimer();
watch(facets, mark, { flush: "sync" });
watch(counts, settle);
watch(
  [selection, search, exact, hideWithoutData, selectedOnly],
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
  <Story title="VariableGridTopicNav" :spec="spec">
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
      <label v-if="stackBar" class="flex cursor-pointer items-center gap-2">
        <Checkbox
          :modelValue="topicHeader"
          @update:modelValue="topicHeader = $event === true"
        />
        Event header per topic
      </label>
      <div class="flex items-center gap-2">
        <label for="topicnav-proposal">Proposal</label>
        <Select
          id="topicnav-proposal"
          v-model="proposal"
          :options="PROPOSALS"
        />
      </div>
      <p role="status" aria-live="polite">
        Last update:
        {{ ms === undefined ? "none yet" : `${ms} ms` }}
      </p>
    </div>

    <div ref="pageEl" class="flex items-start gap-6 max-lg:gap-0">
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
      </DefineFilters>
      <div
        class="sticky z-40 hidden shrink-0 items-start gap-4 overflow-y-auto overscroll-contain lg:flex"
        :style="{
          top: `${stickyTop}px`,
          maxHeight: `calc(100vh - ${stickyTop}px)`,
        }"
      >
        <template v-if="stackBar && mode === 'browse'">
          <nav
            v-if="!topicsCollapsed"
            aria-label="Jump to topic"
            class="w-64 shrink-0 rounded-t-base rounded-b-alt bg-sidebar-gradient p-5"
          >
            <div class="mb-2 flex items-center justify-between gap-2">
              <h2 class="font-bold text-title-contrast">Jump to topic</h2>
              <button
                type="button"
                class="flex h-8 w-8 items-center justify-center text-search-filter-title hover:text-search-filter-group-toggle focus-visible:outline"
                aria-label="Hide jump to topic"
                @click="topicsCollapsed = true"
              >
                <BaseIcon name="double-arrow-left" :width="20" />
              </button>
            </div>
            <Tree
              id="topic-tree"
              :key="`${large}-${view.main}`"
              :modelValue="[]"
              :nodes="treeNodes"
              :expanded="railOpen"
              :current="view.topic"
              :searchable="false"
              navigation
              @nodeClick="goToTopic"
            />
          </nav>
          <button
            v-else
            type="button"
            class="flex h-10 w-10 shrink-0 items-center justify-center text-search-filter-title hover:text-search-filter-group-toggle focus-visible:outline"
            aria-label="Show jump to topic"
            @click="topicsCollapsed = false"
          >
            <BaseIcon name="double-arrow-right" :width="20" />
          </button>
        </template>
        <Sidebar
          v-model:collapsed="collapsed"
          :activeFilterCount="activeFilterCount"
        >
          <ReuseFilters />
        </Sidebar>
      </div>

      <nav
        v-if="rail"
        aria-label="Topics"
        class="sticky top-0 hidden max-h-screen w-56 shrink-0 overflow-auto lg:block"
      >
        <Tree
          id="topic-rail"
          :key="String(large)"
          :modelValue="[]"
          :nodes="railNodes"
          :current="view.topic"
          :expanded="view.main ? [view.main] : []"
          :searchable="false"
          navigation
          @nodeClick="goToTopic"
        />
      </nav>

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
            v-if="stackBar && mode === 'browse'"
            class="lg:hidden"
            type="outline"
            size="small"
            label="Jump to topic"
            @click="open = 'topics'"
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
        <div
          class="flex flex-wrap items-center gap-x-6 gap-y-2 text-title-contrast"
        >
          <ButtonBar v-if="stackBar" role="group" aria-label="View">
            <Button
              :type="mode === 'browse' ? 'primary' : 'outline'"
              size="small"
              label="Browse topics"
              :aria-pressed="mode === 'browse'"
              @click="mode = 'browse'"
            />
            <Button
              :type="mode === 'search' ? 'primary' : 'outline'"
              size="small"
              label="Search results"
              :aria-pressed="mode === 'search'"
              @click="mode = 'search'"
            />
          </ButtonBar>
          <label class="flex cursor-pointer items-center gap-2 text-body-sm">
            <Checkbox
              :modelValue="hideWithoutData"
              @update:modelValue="hideWithoutData = $event === true"
            />
            Hide variables without data
          </label>
          <label class="flex cursor-pointer items-center gap-2 text-body-sm">
            <Checkbox
              :modelValue="selectedOnly"
              @update:modelValue="selectedOnly = $event === true"
            />
            Show selected only
          </label>
          <p class="text-body-sm" role="status">{{ cartLine }}</p>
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
          pageScroll
          :stickyTop="stickyTop"
          mainTopics
          :topicBar="stackBar ? 'stack' : 'band'"
          :topicHeader="topicHeader"
          :flat="stackBar && mode === 'search'"
          @variable-click="openVariable"
          @topicInView="view = $event"
        />
        <div
          v-if="!stackBar"
          class="sticky bottom-0 z-40 flex flex-wrap items-center justify-between gap-2 border border-theme bg-content px-4 py-2"
        >
          <Button
            v-if="view.nextSub"
            type="outline"
            size="small"
            :label="`Next: ${view.nextSub}`"
            @click="goToTopic(view.nextSub)"
          />
          <span v-else></span>
          <Button
            v-if="view.nextMain"
            type="outline"
            size="small"
            :label="`Next main topic: ${view.nextMain} ›`"
            @click="goToTopic(view.nextMain)"
          />
        </div>
      </div>
    </div>

    <Modal
      :visible="open === 'topics'"
      type="left"
      title="Jump to topic"
      @update:visible="open = $event ? 'topics' : undefined"
    >
      <nav aria-label="Jump to topic" class="p-8">
        <Tree
          id="topic-tree-drawer"
          :modelValue="[]"
          :nodes="treeNodes"
          :expanded="railOpen"
          :current="view.topic"
          :searchable="false"
          navigation
          @nodeClick="
            (name: string) => {
              open = undefined;
              goToTopic(name);
            }
          "
        />
      </nav>
    </Modal>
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
