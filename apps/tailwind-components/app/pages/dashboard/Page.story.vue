<script setup lang="ts">
import { ref } from "vue";
import type { DashboardState, IDashboardPanel } from "../../../types/dashboard";
import Button from "../../components/Button.vue";
import DashboardPage from "../../components/dashboard/DashboardPage.vue";
import {
  loadSampleFields,
  loadSamplePaths,
  sampleQuery,
  SAMPLE_ROOTS,
} from "../../utils/dashboard/sampleGroupBy";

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
    order: "count",
    selected: ["Active"],
    layout: { height: 4, width: 1 },
  },
  {
    id: "p2",
    kind: "pivot",
    rows: [{ path: ["design"] }, { path: ["subpopulations", "status"] }],
    columns: { path: ["countries"] },
    order: "count",
    selected: { rows: [], columns: [] },
    layout: { height: 4, width: 2 },
  },
  {
    id: "p3",
    kind: "chart",
    dimension: { path: ["design"] },
    view: "chart",
    order: "count",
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
- The whole dashboard page with no backend. A small in-memory Collections table answers every query, so counts add up and a selection in one panel changes the others.
- A select at the top picks the root table. Collections and Subpopulations are the two roots. The page holds one root. Changing it while panels exist asks for confirmation on the page, then clears the panels.
- A count tile counts the root, or the distinct rows of a table reached through a link, within the other panels' selections. It makes no selection. Its number links to that table in the table explorer.
- Add panel and the pencil in each panel header open one settings dialog. It holds the type (add only), the dimension as a searchable list of paths such as Subpopulations › Countries, order, view, height (full, half or quarter), width, position, and a live preview. Show query sits in the dialog. Nothing changes on the page until Apply.
- A selection shows as a removable filter in one group. The root and panels are two URL keys.
- The panels sit in a grid of 3 columns, 2 on a medium screen and 1 on a narrow one. The settings dialog sets the height (full, half or quarter) and the width (1 to 3 columns). Drag the handle, or set Position in the dialog, to reorder.

- The fields sidebar shows the tree of the root table, one level per opening. Search matches label and description in the levels opened so far. Drag a column onto the page for a chart, onto a chart to replace its dimension, onto a pivot row or column header to add it there. Drag a table onto the page for a count tile. Each row has Add (on hover, focus or when it is the active row) with the same choices as a menu. Arrow keys move, Enter opens a branch.

## Props
| Prop | Type | Default |
|------|------|---------|
| v-model | { root: string or null, panels: IDashboardPanel[] } | |
| query | (query, signal) => Promise | |
| rootTables | { id, label }[] | |
| loadPaths | (rootTableId) => Promise of dimension paths, up to three tables deep | |
| loadFields | (rootTableId, trail) => Promise of the fields one level below the trail. Feeds the fields sidebar and the tree in the settings dialog | |
| tableLink | (tableId, schemaId?) => the link that opens the table in the table explorer | |

## Test Checklist
- [ ] Pick Collections, add a chart of Status and a pivot table of Design by Countries
- [ ] Select a slice, then check the other panel and the filter bar
- [ ] Remove the filter chip, the selection clears
- [ ] Change the dimension of a panel, its own selection drops
- [ ] Pick Subpopulations: the page asks first, and Change root table clears the panels
- [ ] Open the pencil of a panel and Show query in the dialog
- [ ] Add a count tile on Collections and one on Subpopulations, select a slice in a chart, and see both numbers change
- [ ] Load the linked panels: the 2-row chart fills the gap beside the first chart
- [ ] Set a panel to 2 rows and to 3 columns, narrow the window, and see it shrink to fit
- [ ] Open Subpopulations in the fields sidebar and search "countr": the match shows with Subpopulations open
- [ ] Tab into the tree, press Enter on Countries, choose Chart in the Add menu with the keyboard
- [ ] Drag Status onto the chart of Design: the chart changes to Status
- [ ] Drag a column onto a pivot row header and onto its column header
- [ ] Collapse the sidebar with Hide fields and open it again
- [ ] Drag a panel by its handle onto another, then use Position in the dialog and check that focus returns to the pencil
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
      :query="sampleQuery"
      :rootTables="SAMPLE_ROOTS"
      :loadPaths="loadSamplePaths"
      :loadFields="loadSampleFields"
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
