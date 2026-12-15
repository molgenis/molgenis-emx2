<script setup lang="ts">
import { ref } from "vue";
import DimensionPicker from "../../components/cube/DimensionPicker.vue";
import type { IDimensionNode } from "../../utils/cube/dimensionNodes";

const nodes = ref<IDimensionNode[]>([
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
]);

const picked = ref<string[] | null>(null);

const spec = `
## Features
- A button opens a list of dimensions. A table in the list opens its own dimensions, with a path above to go back up.
- Escape closes the list and returns focus to the button.

## Props
| Prop | Type | Default |
|------|------|---------|
| nodes | IDimensionNode[] | |
| rootLabel | string | Table |

## Events
| Event | Payload |
|-------|---------|
| select | path of ids to the picked dimension |
| expand | path of ids to a table whose dimensions are still to load |

## Test Checklist
- [ ] Open the list, pick Design
- [ ] Open Subpopulations, pick Status, then use the path to go back
- [ ] Press Escape, focus returns to the button
`;
</script>

<template>
  <Story title="DimensionPicker" :spec="spec">
    <DimensionPicker
      :nodes="nodes"
      rootLabel="Collections"
      @select="picked = $event"
    />
    <p class="mt-4 text-record-value">
      Picked: {{ picked?.join(" > ") ?? "nothing" }}
    </p>
  </Story>
</template>
