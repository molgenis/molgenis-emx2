<script setup lang="ts">
import { ref } from "vue";
import type { IColumn } from "../../../../metadata-utils/src/types";
import type { ICubePanel, ICubeRow } from "../../../types/cube";
import CubePanel from "../../components/cube/CubePanel.vue";

type ChartPanel = Extract<ICubePanel, { kind: "chart" }>;

const status: IColumn = {
  id: "status",
  label: "Status",
  columnType: "ONTOLOGY",
};
const countries: IColumn = {
  id: "countries",
  label: "Countries",
  columnType: "ONTOLOGY_ARRAY",
};

const names: Record<string, string[]> = {
  status:
    "Active Completed Planned Paused Withdrawn Draft Review Closed Archived Merged Split Lost".split(
      " "
    ),
  countries:
    "Netherlands Germany France Spain Italy Belgium Sweden Norway Denmark Finland Poland Austria".split(
      " "
    ),
};

const counts = [200, 150, 120, 100, 80, 60, 50, 40, 30, 20, 25, 15];

function pageRows(field: string, offset: number): ICubeRow[] {
  return (names[field] ?? [])
    .slice(offset, offset + 10)
    .map((name, i) => ({ _count: counts[offset + i], [field]: { name } }));
}

async function cannedQuery(text: string): Promise<unknown> {
  if (text.includes("orderby")) {
    const field = text.includes("countries") ? "countries" : "status";
    const offset = Number(/offset:(\d+)/.exec(text)?.[1]);
    return { Collections_cube: pageRows(field, offset) };
  }
  const count = text.includes("_is_null:false") ? 900 : 1000;
  return { Collections_cube: [{ _count: count }] };
}

async function failingQuery(): Promise<unknown> {
  throw new Error("Query timed out after 10 s");
}

const chart = (id: string, column: IColumn): ChartPanel => ({
  id,
  kind: "chart",
  dimension: { rootTableId: "Collections", path: [column.id] },
  view: "chart",
  drill: [],
  selected: [],
});

const pie = ref<ChartPanel>(chart("pie", status));
const bars = ref<ChartPanel>(chart("bars", countries));
const table = ref<ChartPanel>({ ...chart("table", status), view: "table" });
const broken = ref<ChartPanel>(chart("broken", status));
const offsets = ref<Record<string, number>>({});

const spec = `
## Features
- A chart panel for one dimension, with canned answers shaped like Collections_cube.
- A dimension that splits the roots is a pie with a rest and none. One that overlaps is horizontal bars.
- Table view, Show query with the raw responses, and an error that stays in its own panel.

## Props
| Prop | Type | Default |
|------|------|---------|
| panel | ICubePanel of kind chart | |
| filter | cube filter | none |
| query | (query, signal) => Promise | |
| columns | IColumn[] | |
| offset | number | 0 |

## Test Checklist
- [ ] Click a slice and a bar to select it
- [ ] Click the rest slice, then Back
- [ ] Show more on the bars
- [ ] Toggle table and Show query
`;
</script>

<template>
  <Story title="CubePanel" :spec="spec">
    <div class="grid gap-4 grid-cols-1">
      <CubePanel
        :panel="pie"
        :query="cannedQuery"
        :columns="[status]"
        :offset="offsets.pie"
        @update:panel="pie = $event"
        @update:offset="offsets.pie = $event"
      />
      <CubePanel
        :panel="bars"
        :query="cannedQuery"
        :columns="[countries]"
        :offset="offsets.bars"
        @update:panel="bars = $event"
        @update:offset="offsets.bars = $event"
      />
      <CubePanel
        :panel="table"
        :query="cannedQuery"
        :columns="[status]"
        @update:panel="table = $event"
      />
      <CubePanel
        :panel="broken"
        :query="failingQuery"
        :columns="[status]"
        @update:panel="broken = $event"
      />
    </div>
  </Story>
</template>
