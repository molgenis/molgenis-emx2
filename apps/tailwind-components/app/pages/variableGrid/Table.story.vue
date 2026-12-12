<script setup lang="ts">
import { computed, ref } from "vue";
import type {
  Count,
  ICountResult,
  IGridFilters,
  IGridVariable,
  IVariableRef,
} from "../../../types/variableGrid";
import { variableKey } from "../../utils/variableGrid/cellKey";

const spec = `
## Features
- Rows grouped under collapsible topic headings, variable sets collapse
- Sticky header with rotated collection event labels
- Cell shows a count, "<threshold" or nothing, with a checkbox when it has data
- Checkboxes for cell, row, column, topic, variable set and all
- WAI-ARIA grid keyboard pattern: one tab stop, arrow keys move, space ticks, Enter expands or opens

## Props
| Prop | Type | Default |
|------|------|---------|
| variables | IGridVariable[] | |
| filters | IGridFilters | |
| counts | ICountResult, undefined until the first result | |
| loading | boolean, keeps showing the last counts | false |
| threshold | number, shown as <15 | |
| selectionStyle | "checkbox" or "cell" | checkbox |
| v-model | ReadonlySet<string> of cell keys | |

## Test Checklist
- [ ] Tab reaches the grid once, arrow keys move between cells, space ticks a cell
- [ ] Collapsing a variable set keeps its cells in the "Select all" checkbox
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

const n = (count: number): Count => ({ kind: "count", n: count });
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
};

const LARGE_EVENTS = Array.from({ length: 10 }, (_, i) => `E${i + 1}`);
function generated() {
  const topics = Array.from({ length: 50 }, (_, i) => ({
    name: `Topic ${i + 1}`,
  }));
  const variables = Array.from({ length: 5000 }, (_, i) =>
    variable(
      `var${i + 1}`,
      [`Topic ${(i % 50) + 1}`],
      i % 10 === 0 ? `Set ${(i % 50) + 1}` : undefined
    )
  );
  const cells = new Map(
    variables.map((v, i) => [
      variableKey(ref_(v.name)),
      row(
        Object.fromEntries(
          LARGE_EVENTS.flatMap((e, j): [string, Count][] =>
            (i + j) % 7 === 0
              ? []
              : [[e, (i + j) % 11 === 0 ? below : n(20 + ((i * j) % 900))]]
          )
        )
      ),
    ])
  );
  return {
    variables,
    topics,
    counts: { total: { kind: "count", n: 1500 }, cells } as ICountResult,
  };
}
let largeSet: ReturnType<typeof generated> | undefined;

const selection = ref<ReadonlySet<string>>(new Set());
const large = ref(false);
const cellStyle = ref(false);
const loading = ref(false);
const noEvents = ref(false);
const hideWithoutData = ref(true);
const search = ref("");
const clicked = ref("");

const data = computed(() => {
  if (!large.value) {
    return {
      variables: smallVariables,
      topics: smallTopics,
      counts: smallCounts,
      events: ["1A", "2A", "3A"],
    };
  }
  largeSet ??= generated();
  return { ...largeSet, events: LARGE_EVENTS };
});

const filters = computed<IGridFilters>(() => ({
  search: search.value,
  exact: false,
  topics: [],
  topicTree: data.value.topics,
  collectionEvents: noEvents.value ? [] : data.value.events,
  hideWithoutData: hideWithoutData.value,
}));
</script>

<template>
  <Story title="VariableGridTable" :spec="spec">
    <div class="my-4 flex flex-wrap items-center gap-4 text-title-contrast">
      <label class="flex items-center gap-2">
        <InputCheckbox v-model="large" /> 5000 variables, 10 collection events
      </label>
      <label class="flex items-center gap-2">
        <InputCheckbox v-model="cellStyle" /> Cell is the toggle, no checkbox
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
        Search
        <input
          v-model="search"
          type="search"
          class="border border-input bg-input px-2 py-1"
        />
      </label>
    </div>
    <VariableGridTable
      v-model="selection"
      :variables="data.variables"
      :filters="filters"
      :counts="data.counts"
      :selection-style="cellStyle ? 'cell' : 'checkbox'"
      :loading="loading"
      :threshold="15"
      @variable-click="clicked = $event.name"
    />
    <p class="mt-4 text-title-contrast">
      Selected cells: {{ selection.size }}. Last clicked variable:
      {{ clicked || "none" }}
    </p>
  </Story>
</template>
