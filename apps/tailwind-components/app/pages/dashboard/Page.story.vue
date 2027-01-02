<script setup lang="ts">
import { onMounted, ref } from "vue";
import type { IColumn } from "../../../../metadata-utils/src/types";
import type { DashboardState, IDashboardPanel } from "../../../types/dashboard";
import Button from "../../components/Button.vue";
import DashboardPage from "../../components/dashboard/DashboardPage.vue";
import fetchGraphql from "../../composables/fetchGraphql";
import fetchMetadata from "../../composables/fetchMetadata";
import {
  loadDimensionPaths,
  loadFields,
} from "../../utils/dashboard/dimensionNodes";

const schemaId = "catalogue-demo";
const rootTables = ref<{ id: string; label: string }[]>([]);

onMounted(async () => {
  const metadata = await fetchMetadata(schemaId);
  rootTables.value = metadata.tables
    .filter((table) => table.tableType === "DATA")
    .map((table) => ({ id: table.id, label: table.label ?? table.id }));
});

const query = (text: string, signal: AbortSignal) =>
  fetchGraphql(schemaId, text, {}, { signal });
const loadPaths = (rootTableId: string) =>
  loadDimensionPaths(schemaId, rootTableId);
const fieldsOf = (rootTableId: string, trail: IColumn[]) =>
  loadFields(schemaId, rootTableId, trail);

const state = ref<DashboardState>({
  root: null,
  panels: [],
  dashboard: null,
});

const linked: IDashboardPanel[] = [
  {
    id: "p1",
    kind: "chart",
    dimension: { path: ["status"] },
    view: "chart",
    selected: ["Active"],
    layout: { height: 4, width: 1 },
  },
  {
    id: "p2",
    kind: "pivot",
    rows: [{ path: ["design"] }, { path: ["subpopulations", "status"] }],
    columns: { path: ["countries"] },
    selected: { rows: [], columns: [] },
    layout: { height: 4, width: 2 },
  },
  {
    id: "p3",
    kind: "chart",
    dimension: { path: ["design"] },
    view: "chart",
    selected: [],
    layout: { height: 2, width: 1 },
  },
  {
    id: "p4",
    kind: "count",
    path: [],
    layout: { height: 2, width: 1 },
  },
  {
    id: "p5",
    kind: "count",
    path: ["subpopulations"],
    layout: { height: 2, width: 1 },
  },
];

const tableLink = (tableId: string) => `#table-${tableId}`;

function start() {
  state.value = { root: null, panels: [], dashboard: null };
}

function loadLinked() {
  state.value = {
    root: "Collections",
    panels: structuredClone(linked),
    dashboard: null,
  };
}

const spec = `
## Features
- The whole dashboard page on the catalogue-demo schema. The live backend answers every query, so counts add up and a selection in one panel changes the others.
- A select at the top picks the root table. Every data table of the schema is a root. The page holds one root. Changing it while panels exist asks for confirmation on the page, then clears the panels.
- A count tile counts the root, or the distinct rows of a table reached through a link, within the other panels' selections. It makes no selection. Its number links to that table in the table explorer.
- A panel changes in place. The menu (vertical dots) of a chart starts with Show as table and Show as count, and the menu of a table starts with Show as chart and Show as count. A panel in count view shows one number, the count of root rows that match the other panels' selections, and offers Show as chart and Show as table. Its dimensions and selection stay, and its own selection filters no other panel. A table with more dimensions cannot go back to a chart, and the disabled Show as chart says why. A pivot table has no Total row for a block of one row. A number column with groupBreaks in the model is a field with the tag number. Its groups are bins in value order, such as under 100, 100 to 1000 and 100,000 and over, labelled by the backend. Rows with no value show as "<empty>" in italics where the label is its own element. The cross on a row level or on the column header removes that dimension. The menu then holds Hide subtotals or Show subtotals (tables with two or more row levels), Show query and Remove panel.
- A selection shows as a removable filter in one group. The root and panels are two URL keys.
- The panels sit in a grid of 3 columns, 2 on a medium screen and 1 on a narrow one. Drag the corner or an edge to resize a panel, and drag the handle to move it.

- The fields sidebar shows the tree of the root table, one level per opening. Search matches label and description in the levels opened so far. Drag a column onto the page for a chart, onto a chart to replace its dimension, onto a table row header to add a level and onto its column header to set the column. Drag a table onto the page for a count tile. Each row has Add (on hover, focus or when it is the active row) with the same choices as a menu. Arrow keys move, Enter opens a branch.

## Props
| Prop | Type | Default |
|------|------|---------|
| v-model | { root: string or null, panels: IDashboardPanel[] } | |
| query | (query, signal) => Promise | |
| rootTables | { id, label }[] | |
| loadPaths | (rootTableId) => Promise of dimension paths, up to three tables deep | |
| loadFields | (rootTableId, trail) => Promise of the fields one level below the trail. Feeds the fields sidebar | |
| tableLink | (tableId, schemaId?) => the link that opens the table in the table explorer | |

## Test Checklist
- [ ] Pick Collections, drag Status onto the page for a chart, and Design for a second one
- [ ] Select a slice, then check the other panel and the filter bar
- [ ] Remove the filter chip, the selection clears
- [ ] Drag Design onto the chart of Status, its own selection drops
- [ ] Pick another root table: the page asks first, and Change root table clears the panels
- [ ] Open the menu of a panel and choose Show query
- [ ] Add a count tile on Collections and one on a linked table, select a slice in a chart, and see both numbers change
- [ ] Load the linked panels: the 2-row chart fills the gap beside the first chart
- [ ] Drag the corner of a panel to 2 rows and 3 columns, narrow the window, and see it shrink to fit
- [ ] Open a linked table in the fields sidebar and search for one of its fields: the match shows with that table open
- [ ] Tab into the tree, press Enter on Countries, choose Chart in the Add menu with the keyboard
- [ ] Drag Status onto the chart of Design: the chart changes to Status
- [ ] Drag a column onto a pivot row header and onto its column header
- [ ] Collapse the sidebar with Hide field list and open it again
- [ ] Drag a panel by its handle onto another
- [ ] Show a chart as a table, drag a column onto its column header, then remove a level with its cross
- [ ] Open the menu of a table with two dimensions: Show as chart is disabled and gives its reason
- [ ] Hide subtotals on a table with two row levels, then Show subtotals
- [ ] Show a chart as a count and back: the chart returns with its selection
- [ ] Remove a panel from its menu and check that focus moves to the next panel's menu
`;
</script>

<template>
  <div class="flex flex-col gap-4">
    <div class="flex flex-wrap gap-2">
      <Button
        type="secondary"
        size="small"
        label="Start empty"
        @click="start"
      />
      <Button
        type="secondary"
        size="small"
        label="Load linked panels"
        @click="loadLinked"
      />
    </div>
    <DashboardPage
      v-model="state"
      :query="query"
      :rootTables="rootTables"
      :loadPaths="loadPaths"
      :loadFields="fieldsOf"
      :tableLink="tableLink"
    />
    <details>
      <summary class="cursor-pointer text-record-label">
        URL state, the root and panels keys
      </summary>
      <pre
        data-url-state
        class="whitespace-pre-wrap break-all text-body-sm text-record-value"
        >{{ JSON.stringify(state) }}</pre
      >
    </details>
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
