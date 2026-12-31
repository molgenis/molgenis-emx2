<script setup lang="ts">
import { ref } from "vue";
import type { IColumn } from "../../../../metadata-utils/src/types";
import type {
  IDashboardDimension,
  IDashboardPanel,
  IGroupByRow,
} from "../../../types/dashboard";
import DashboardChartPanel from "../../components/dashboard/DashboardChartPanel.vue";
import DashboardPivotPanel from "../../components/dashboard/DashboardPivotPanel.vue";
import {
  loadSamplePaths,
  sampleQuery,
} from "../../utils/dashboard/sampleGroupBy";

type ChartPanel = Extract<IDashboardPanel, { kind: "chart" }>;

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

const groups: Record<string, [string, number][]> = {
  status: [
    ["Active", 150],
    ["Completed", 120],
    ["Planned", 100],
    ["Paused", 90],
    ["Withdrawn", 80],
    ["Draft", 70],
    ["Review", 60],
    ["Closed", 50],
    ["Archived", 40],
    ["Merged", 30],
    ["Split", 20],
    ["Lost", 18],
    ["Found", 16],
    ["Moved", 14],
    ["Renamed", 12],
    ["Blocked", 10],
    ["Queued", 8],
    ["Expired", 6],
    ["Renewed", 4],
    ["Unknown", 2],
  ],
  countries: [
    ["Netherlands", 400],
    ["Germany", 300],
    ["France", 250],
    ["Spain", 200],
    ["Italy", 150],
    ["Belgium", 120],
    ["Sweden", 100],
    ["Norway", 80],
    ["Denmark", 60],
    ["Finland", 50],
    ["Poland", 40],
    ["Austria", 30],
  ],
};
const withValueCount: Record<string, number> = { status: 900, countries: 800 };

const windowOf = (text: string) => ({
  offset: Number(/offset:(\d+)/.exec(text)?.[1] ?? 0),
  limit: Number(/limit:(\d+)/.exec(text)?.[1] ?? 10),
});

function pageRows(field: string, text: string): IGroupByRow[] {
  const { offset, limit } = windowOf(text);
  const all = groups[field] ?? [];
  const ordered = text.includes("_count:DESC")
    ? all
    : [...all].sort(([a], [b]) => a.localeCompare(b));
  return ordered
    .slice(offset, offset + limit)
    .map(([name, count]) => ({ _count: count, [field]: { name } }));
}

async function cannedQuery(text: string): Promise<unknown> {
  const field = text.includes("countries") ? "countries" : "status";
  if (text.includes("orderby")) {
    return { Collections_groupBy: pageRows(field, text) };
  }
  const count = text.includes("_is_null:false") ? withValueCount[field] : 1000;
  return { Collections_groupBy: [{ _count: count }] };
}

async function failingQuery(): Promise<unknown> {
  throw new Error("Query timed out after 10 s");
}

const chart = (id: string, column: IColumn): ChartPanel => ({
  id,
  kind: "chart",
  dimension: { path: [column.id] },
  view: "chart",
  order: "count",
  selected: [],
  layout: { height: 4, width: 1 },
});

type PivotPanel = Extract<IDashboardPanel, { kind: "pivot" }>;

const design: IColumn = {
  id: "design",
  label: "Design",
  columnType: "ONTOLOGY",
};
const subpopulations: IColumn = {
  id: "subpopulations",
  label: "Subpopulations",
  columnType: "REFBACK",
  refTableId: "Subpopulations",
};
const byId: Record<string, IColumn> = Object.fromEntries(
  [status, countries, design, subpopulations].map((column) => [
    column.id,
    column,
  ])
);
const resolve = (dimension: IDashboardDimension): IColumn[] =>
  dimension.path.map((id) => byId[id]!);

const paths = await loadSamplePaths("Collections");

const pivot = ref<PivotPanel>({
  id: "pivot",
  kind: "pivot",
  rows: [{ path: ["design"] }, { path: ["subpopulations", "status"] }],
  columns: { path: ["countries"] },
  order: "count",
  selected: { rows: [], columns: [] },
  layout: { height: 4, width: 2 },
});

const pie = ref<ChartPanel>(chart("pie", status));
const bars = ref<ChartPanel>(chart("bars", countries));
const table = ref<ChartPanel>({ ...chart("table", status), view: "table" });
const broken = ref<ChartPanel>(chart("broken", status));

const spec = `
## Features
- A chart panel for one dimension, with canned answers shaped like Collections_groupBy.
- A dimension that splits the roots is a pie with a rest and none. One that overlaps is horizontal bars.
- Order comes from the panel: count order, or label order with every group in label order, 10 at a time. A pie shows only in count order.
- Table view, and an error that stays in its own panel. The panel hands its queries and raw responses to the page in a log event.
- A pivot table of design by countries. Rows show the top 10, the rest and none, with a total row and column. A cell shows the root count and the count of each node on the paths, such as subpopulations. The second row level, subpopulations by status, applies to every design.

## Props
| Prop | Type | Default |
|------|------|---------|
| root | string | |
| panel | IDashboardPanel of kind chart | |
| filter | filter | none |
| query | (query, signal) => Promise | |
| columns | IColumn[] | |
| resolve | (dimension) => IColumn[] | pivot only |
| paths | IDimensionPath[] | pivot only |

## Test Checklist
- [ ] Click a slice and a bar to select it
- [ ] Click the rest slice, then Back
- [ ] Show next 10 as the last row of the bars
- [ ] Order: Label turns a pie into bars in alphabetical order, with Show next 10 and none last
- [ ] Toggle the table view
- [ ] Pivot: click a row label for Select, Add level for a new row level, the cross to remove a level, the caret to show or hide sub-rows
- [ ] Pivot: Hide empty rows and columns
`;
</script>

<template>
  <div class="flex flex-col gap-4">
    <div class="grid gap-4 grid-cols-1">
      <DashboardChartPanel
        root="Collections"
        :panel="pie"
        :query="cannedQuery"
        :columns="[status]"
        @update:panel="pie = $event"
      />
      <DashboardChartPanel
        root="Collections"
        :panel="bars"
        :query="cannedQuery"
        :columns="[countries]"
        @update:panel="bars = $event"
      />
      <DashboardChartPanel
        root="Collections"
        :panel="table"
        :query="cannedQuery"
        :columns="[status]"
        @update:panel="table = $event"
      />
      <DashboardPivotPanel
        root="Collections"
        :panel="pivot"
        :query="sampleQuery"
        :resolve="resolve"
        :paths="paths"
        @update:panel="pivot = $event"
      />
      <DashboardChartPanel
        root="Collections"
        :panel="broken"
        :query="failingQuery"
        :columns="[status]"
        @update:panel="broken = $event"
      />
    </div>
    <details>
      <summary class="cursor-pointer text-record-label">
        Spec and test checklist
      </summary>
      <pre class="whitespace-pre-wrap text-body-sm text-record-value">{{
        spec
      }}</pre>
    </details>
  </div>
</template>
