<script setup lang="ts">
import { ref } from "vue";
import type { ICubePanel } from "../../../types/cube";
import Button from "../../components/Button.vue";
import CubePage from "../../components/cube/CubePage.vue";
import {
  loadSampleChildren,
  loadSampleRoot,
  sampleQuery,
  SAMPLE_ROOTS,
} from "../../utils/cube/sampleCube";

const panels = ref<ICubePanel[]>([]);

const linked: ICubePanel[] = [
  {
    id: "p1",
    kind: "chart",
    dimension: { rootTableId: "Collections", path: ["status"] },
    view: "chart",
    drill: [],
    selected: ["Active"],
  },
  {
    id: "p2",
    kind: "pivot",
    rows: { rootTableId: "Collections", path: ["design"] },
    columns: { rootTableId: "Collections", path: ["countries"] },
    expanded: [],
    selected: { rows: [], columns: [] },
  },
];

function loadLinked() {
  panels.value = structuredClone(linked);
}

const spec = `
## Features
- The whole cube page with no backend. A small in-memory Collections table answers every query, so counts add up and a selection in one panel changes the others on the same root.
- Add panel asks for the type, the root table and the dimensions. Collections and Subpopulations are the two roots.
- A selection shows as a removable filter, grouped per root. The panels value is the one URL key.

## Props
| Prop | Type | Default |
|------|------|---------|
| panels (v-model) | ICubePanel[] | [] |
| query | (query, signal) => Promise | |
| rootTables | string[] | |
| loadRoot | (rootTableId) => Promise of dimension nodes | |
| loadChildren | (node) => Promise of dimension nodes | |

## Test Checklist
- [ ] Add a chart of Status and a pivot table of Design by Countries on Collections
- [ ] Select a slice, then check the other panel and the filter bar
- [ ] Remove the filter chip, the selection clears
- [ ] Change the dimension of a panel, its own selection drops
- [ ] Add a panel on Subpopulations, it does not share the Collections filter
- [ ] Open Show query on a panel
`;
</script>

<template>
  <Story title="CubePage" :spec="spec">
    <div class="flex flex-col gap-4">
      <div class="flex gap-2">
        <Button
          type="secondary"
          size="small"
          label="Start empty"
          @click="panels = []"
        />
        <Button
          type="secondary"
          size="small"
          label="Load two linked panels"
          @click="loadLinked"
        />
      </div>
      <CubePage
        v-model:panels="panels"
        :query="sampleQuery"
        :rootTables="SAMPLE_ROOTS"
        :loadRoot="loadSampleRoot"
        :loadChildren="loadSampleChildren"
      />
      <details>
        <summary class="cursor-pointer text-record-label">
          URL state, the panels key
        </summary>
        <pre
          data-url-state
          class="whitespace-pre-wrap break-all text-sm text-record-value"
          >{{ JSON.stringify(panels) }}</pre
        >
      </details>
    </div>
  </Story>
</template>
