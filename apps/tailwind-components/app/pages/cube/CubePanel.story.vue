<script setup lang="ts">
import { ref } from "vue";
import type { IColumn } from "../../../../metadata-utils/src/types";
import type { ICubeDimension, ICubePanel, ICubeRow } from "../../../types/cube";
import CubePanel from "../../components/cube/CubePanel.vue";
import CubePivotPanel from "../../components/cube/CubePivotPanel.vue";
import type { IDimensionNode } from "../../utils/cube/dimensionNodes";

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

function pageRows(field: string, offset: number): ICubeRow[] {
  return (groups[field] ?? [])
    .slice(offset, offset + 10)
    .map(([name, count]) => ({ _count: count, [field]: { name } }));
}

async function cannedQuery(text: string): Promise<unknown> {
  const field = text.includes("countries") ? "countries" : "status";
  if (text.includes("orderby")) {
    const offset = Number(/offset:(\d+)/.exec(text)?.[1]);
    return { Collections_cube: pageRows(field, offset) };
  }
  const count = text.includes("_is_null:false") ? withValueCount[field] : 1000;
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

type PivotPanel = Extract<ICubePanel, { kind: "pivot" }>;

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
const resolve = (dimension: ICubeDimension): IColumn[] =>
  dimension.path.map((id) => byId[id]!);

const nodes: IDimensionNode[] = [
  { kind: "dimension", id: "design", label: "Design", columnType: "ONTOLOGY" },
  {
    kind: "dimension",
    id: "countries",
    label: "Countries",
    columnType: "ONTOLOGY_ARRAY",
  },
  {
    kind: "navigation",
    id: "subpopulations",
    label: "Subpopulations",
    columnType: "REFBACK",
    refSchemaId: "catalogue-demo",
    refTableId: "Subpopulations",
    cubeTypeName: "Subpopulations_cube",
    children: [
      {
        kind: "dimension",
        id: "status",
        label: "Status",
        columnType: "ONTOLOGY",
      },
    ],
  },
];

const designCounts: [string, number][] = [
  ["Cohort", 400],
  ["Case-control", 250],
  ["Cross-sectional", 150],
];
const countryCounts: [string, number][] = [
  ["Netherlands", 500],
  ["Germany", 300],
  ["France", 200],
  ["Belgium", 120],
];
const designByCountry: Record<string, Record<string, number>> = {
  Cohort: { Netherlands: 220, Germany: 110, France: 60, Belgium: 30 },
  "Case-control": { Netherlands: 120, Germany: 80, France: 20 },
  "Cross-sectional": { Netherlands: 60, Germany: 30, Belgium: 5 },
  none: { Netherlands: 30, Germany: 10, France: 10 },
};
const cohortSubpopulations: Record<string, Record<string, [number, number]>> = {
  Open: { Netherlands: [90, 140], Germany: [50, 70], France: [20, 25] },
  Closed: { Netherlands: [60, 80], Germany: [30, 33] },
};

async function pivotQuery(text: string): Promise<unknown> {
  const cube = (rows: unknown[]) => ({ Collections_cube: rows });
  const named = (field: string, name: string, count: number) => ({
    _count: count,
    [field]: { name },
  });
  if (text.includes("orderby")) {
    if (text.includes("{subpopulations:{status:{name:ASC}}}")) {
      return cube([
        { _count: 150, subpopulations: { status: { name: "Open" } } },
        { _count: 90, subpopulations: { status: { name: "Closed" } } },
      ]);
    }
    if (text.includes("{countries:{name:ASC}}")) {
      return cube(countryCounts.map(([n, c]) => named("countries", n, c)));
    }
    return cube(designCounts.map(([n, c]) => named("design", n, c)));
  }
  if (text.endsWith("{_count}}")) {
    if (text.includes("_is_null:false")) return cube([{ _count: 950 }]);
    return cube([{ _count: text.includes('equals:"Cohort"') ? 400 : 1000 }]);
  }
  if (text.includes("_count design{name}")) {
    return cube(
      Object.entries(designByCountry).flatMap(([name, countries]) =>
        Object.entries(countries).map(([country, count]) => ({
          _count: count,
          design: name === "none" ? null : { name },
          countries: { name: country },
        }))
      )
    );
  }
  return cube(
    Object.entries(cohortSubpopulations).flatMap(([name, countries]) =>
      Object.entries(countries).map(([country, [roots, subs]]) => ({
        _count: roots,
        subpopulations: { _count: subs, status: { name } },
        countries: { name: country },
      }))
    )
  );
}

const pivot = ref<PivotPanel>({
  id: "pivot",
  kind: "pivot",
  rows: { rootTableId: "Collections", path: ["design"] },
  columns: { rootTableId: "Collections", path: ["countries"] },
  expanded: [
    {
      at: ["Cohort"],
      by: { rootTableId: "Collections", path: ["subpopulations", "status"] },
    },
  ],
  selected: { rows: [], columns: [] },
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
- A pivot table of design by countries. Rows show the top 10, the rest and none, with a total row and column. A cell shows the root count and the count of each node on the paths, such as subpopulations. Cohort is expanded through subpopulations.

## Props
| Prop | Type | Default |
|------|------|---------|
| panel | ICubePanel of kind chart | |
| filter | cube filter | none |
| query | (query, signal) => Promise | |
| columns | IColumn[] | |
| offset | number | 0 |
| resolve | (dimension) => IColumn[] | pivot only |
| nodes | IDimensionNode[] | pivot only |

## Test Checklist
- [ ] Click a slice and a bar to select it
- [ ] Click the rest slice, then Back
- [ ] Show more on the bars
- [ ] Toggle table and Show query
- [ ] Pivot: click a row label for Select and Pick a dimension, click + to expand, click − to collapse
- [ ] Pivot: Hide empty rows and columns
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
      <CubePivotPanel
        :panel="pivot"
        :query="pivotQuery"
        :resolve="resolve"
        :nodes="nodes"
        @update:panel="pivot = $event"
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
