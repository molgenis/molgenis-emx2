<script setup lang="ts">
import { computed, ref, shallowRef, watch } from "vue";
import { useStickyPage } from "../../composables/useStickyPage";
import type {
  Count,
  ICountResult,
  IGridFilters,
  IGridVariable,
  IVariableRef,
} from "../../../types/variableGrid";
import { variableKey } from "../../utils/variableGrid/cellKey";
import {
  generatedShopFixture,
  type IShopFixture,
} from "../../utils/variableGrid/shopFixture";

const spec = `
## Features
- The grid scrolls with the page: the column header, the heading stack and the names column stay in view; sideways it scrolls inside its own area (scrollbar pinned to the bottom, shift+wheel, trackpad, touch)
- Topics start collapsed and open one level at a time; the next heading is pinned at the bottom
- Event header per block with checkboxes for the block, Other variables groups, variable sets
- Rows show the label, the name and a details button; every heading shows its count
- Cell shows a count, "<threshold" or nothing, with a checkbox when it has data
- The manager switch adds the checkboxes for all, and per collection event, in the column header
- WAI-ARIA grid keyboard pattern: one tab stop, arrow keys move, space ticks, Enter expands or opens

## Props
| Prop | Type | Default |
|------|------|---------|
| variables | IGridVariable[] | |
| filters | IGridFilters | |
| counts | ICountResult, undefined until the first result | |
| loading | boolean, keeps showing the last counts | false |
| threshold | number, shown as <15 | |
| pageScroll, stickyTop, mainTopics, topicBar="stack" | page scroll with the heading stack | |
| manager | boolean, column header checkboxes | false |
| v-model | ReadonlySet<string> of cell keys | |

## Test Checklist
- [ ] Tab reaches the grid once, arrow keys move between cells, space ticks a cell
- [ ] Scroll the page and the grid sideways: header, heading stack and names column stay
- [ ] Hide variables without data hides empty rows and columns
- [ ] Loading shows placeholders and no checkboxes
`;

const ref_ = (name: string): IVariableRef => ({ table: "Shop", name });
const variable = (
  name: string,
  topics: string[],
  variableSet?: string
): IGridVariable => ({
  table: { name: "Shop" },
  name,
  label: `Label of ${name}`,
  keywords: topics.map((t) => ({ name: t })),
  ...(variableSet ? { variableSet: { name: variableSet } } : {}),
});

const smallVariables = [
  variable("height", ["Body"], "Anthropometry"),
  variable("weight", ["Body"], "Anthropometry"),
  variable("bmi", ["Body", "Heart"]),
  variable("systolic", ["Heart"]),
  variable("smoking", ["Lifestyle"]),
  variable("unmeasured", ["Lifestyle"]),
];
const smallTopics = [
  { name: "Health" },
  { name: "Body", parent: { name: "Health" } },
  { name: "Heart", parent: { name: "Health" } },
  { name: "Lifestyle" },
];

const n = (count: number): Exclude<Count, { kind: "noData" }> => ({
  kind: "count",
  n: count,
});
const below: Count = { kind: "belowThreshold" };
const row = (cells: Record<string, Count>): ReadonlyMap<string, Count> =>
  new Map(Object.entries(cells));
const smallCounts: ICountResult = {
  total: { kind: "count", n: 1500 },
  cells: new Map([
    [
      variableKey(ref_("height")),
      row({ "1A": n(1480), "2A": n(1200), "3A": n(900) }),
    ],
    [variableKey(ref_("weight")), row({ "1A": n(1470), "2A": n(1190) })],
    [variableKey(ref_("bmi")), row({ "1A": n(1460), "3A": below })],
    [variableKey(ref_("systolic")), row({ "2A": n(1100), "3A": n(870) })],
    [variableKey(ref_("smoking")), row({ "1A": n(1300), "2A": below })],
  ]),
  events: new Map([
    ["1A", n(1500)],
    ["2A", n(1300)],
    ["3A", n(1000)],
  ]),
};

const largeFixture = shallowRef<IShopFixture>();
const largeCounts = shallowRef<ICountResult>();

const selection = ref<ReadonlySet<string>>(new Set());
const large = ref(false);
const loading = ref(false);
const noEvents = ref(false);
const hideWithoutData = ref(true);
const search = ref("");
const clicked = ref("");
const manager = ref(false);
const pageEl = ref<HTMLElement>();
const { stickyTop } = useStickyPage(pageEl);

watch(large, async (on) => {
  if (!on || largeCounts.value) return;
  largeFixture.value = generatedShopFixture(15);
  largeCounts.value = await largeFixture.value.countFunction({
    sex: [],
    subpopulations: [],
  });
});

const data = computed(() => {
  if (!large.value) {
    return {
      variables: smallVariables,
      topics: smallTopics,
      counts: smallCounts,
      events: ["1A", "2A", "3A"],
    };
  }
  return {
    variables: largeFixture.value?.variables ?? [],
    topics: largeFixture.value?.topics ?? [],
    counts: largeCounts.value,
    events: largeFixture.value?.collectionEvents ?? [],
  };
});

const filters = computed<IGridFilters>(() => ({
  search: search.value,
  exact: false,
  topicTree: data.value.topics,
  collectionEvents: noEvents.value ? [] : data.value.events,
  hideWithoutData: hideWithoutData.value,
}));
</script>

<template>
  <Story title="VariableGridTable" :spec="spec">
    <div class="my-4 flex flex-wrap items-center gap-4 text-title-contrast">
      <label class="flex items-center gap-2">
        <InputCheckbox v-model="large" /> 37,000 variables, 26 collection events
      </label>
      <label class="flex items-center gap-2">
        <InputCheckbox v-model="loading" /> Loading
      </label>
      <label class="flex items-center gap-2">
        <InputCheckbox v-model="noEvents" /> No collection event selected
      </label>
      <label class="flex items-center gap-2">
        <InputCheckbox v-model="hideWithoutData" /> Hide variables without data
      </label>
      <label class="flex items-center gap-2">
        <InputCheckbox v-model="manager" /> Manager (mock)
      </label>
      <label class="flex items-center gap-2">
        Search
        <input
          v-model="search"
          type="search"
          class="border border-input bg-input px-2 py-1"
        />
      </label>
    </div>
    <div ref="pageEl">
      <VariableGridTable
        v-model="selection"
        :variables="data.variables"
        :filters="filters"
        :counts="data.counts"
        :loading="loading"
        :threshold="15"
        pageScroll
        :stickyTop="stickyTop"
        mainTopics
        topicBar="stack"
        :manager="manager"
        @variable-click="clicked = $event.name"
      />
    </div>
    <p class="mt-4 text-title-contrast">
      Selected cells: {{ selection.size }}. Last clicked variable:
      {{ clicked || "none" }}
    </p>
  </Story>
</template>
