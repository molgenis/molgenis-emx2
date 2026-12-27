<script setup lang="ts">
import { ref } from "vue";
import type { CubePageState, ICubePanel } from "../../../types/cube";
import Button from "../../components/Button.vue";
import CubePage from "../../components/cube/CubePage.vue";
import {
  loadSamplePaths,
  sampleQuery,
  SAMPLE_ROOTS,
} from "../../utils/cube/sampleCube";

const state = ref<CubePageState>({ root: null, panels: [] });

const linked: ICubePanel[] = [
  {
    id: "p1",
    kind: "chart",
    dimension: { path: ["status"] },
    view: "chart",
    drill: [],
    order: "count",
    selected: ["Active"],
  },
  {
    id: "p2",
    kind: "pivot",
    rows: [{ path: ["design"] }, { path: ["subpopulations", "status"] }],
    columns: { path: ["countries"] },
    order: "count",
    selected: { rows: [], columns: [] },
  },
];

function start() {
  state.value = { root: null, panels: [] };
}

function loadLinked() {
  state.value = { root: "Collections", panels: structuredClone(linked) };
}

const spec = `
## Features
- The whole cube page with no backend. A small in-memory Collections table answers every query, so counts add up and a selection in one panel changes the others.
- A select at the top picks the root table. Collections and Subpopulations are the two roots. The page holds one root. Changing it while panels exist asks for confirmation on the page, then clears the panels.
- Add panel asks for the type and the dimensions. The dimension is a searchable list of paths such as Subpopulations › Countries.
- A selection shows as a removable filter in one group. The root and panels are two URL keys.

## Props
| Prop | Type | Default |
|------|------|---------|
| v-model | { root: string or null, panels: ICubePanel[] } | |
| query | (query, signal) => Promise | |
| rootTables | { id, label }[] | |
| loadPaths | (rootTableId) => Promise of dimension paths, up to three tables deep | |

## Test Checklist
- [ ] Pick Collections, add a chart of Status and a pivot table of Design by Countries
- [ ] Select a slice, then check the other panel and the filter bar
- [ ] Remove the filter chip, the selection clears
- [ ] Change the dimension of a panel, its own selection drops
- [ ] Pick Subpopulations: the page asks first, and Change root table clears the panels
- [ ] Open Show query on a panel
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
        label="Load two linked panels"
        @click="loadLinked"
      />
    </div>
    <CubePage
      v-model="state"
      :query="sampleQuery"
      :rootTables="SAMPLE_ROOTS"
      :loadPaths="loadSamplePaths"
    />
    <details>
      <summary class="cursor-pointer text-record-label">
        URL state, the root and panels keys
      </summary>
      <pre
        data-url-state
        class="whitespace-pre-wrap break-all text-sm text-record-value"
        >{{ JSON.stringify(state) }}</pre
      >
    </details>
    <details>
      <summary class="cursor-pointer text-record-label">
        Spec and test checklist
      </summary>
      <pre class="whitespace-pre-wrap text-sm text-record-value">{{
        spec
      }}</pre>
    </details>
  </div>
</template>
