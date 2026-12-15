<script setup lang="ts">
import { ref } from "vue";
import DimensionPicker from "../../components/cube/DimensionPicker.vue";
import type { IDimensionNode } from "../../utils/cube/dimensionNodes";

const nodes = ref<IDimensionNode[]>([
  {
    kind: "dimension",
    id: "design",
    label: "Design",
    columnType: "ONTOLOGY",
    description: "How the study collects its data, for example longitudinal.",
  },
  {
    kind: "dimension",
    id: "countries",
    label: "Countries",
    columnType: "ONTOLOGY_ARRAY",
  },
  { kind: "dimension", id: "open", label: "Open", columnType: "BOOL" },
  { kind: "dimension", id: "start", label: "Start", columnType: "DATE" },
  { kind: "dimension", id: "kind", label: "Kind", columnType: "ENUM" },
  {
    kind: "dimension",
    id: "site",
    label: "Site",
    columnType: "RADIO",
    refTableId: "Sites",
  },
  {
    kind: "navigation",
    id: "subpopulations",
    label: "Subpopulations",
    columnType: "REFBACK",
    description: "The groups of people inside the collection.",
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
- A search box above the list filters the columns of the table shown by label. It clears when you go into a table or back.
- Each column shows its type in plain words, and an (i) with its description when it has one.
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
- [ ] Type in the search box, the list narrows; a word that matches nothing shows a message
- [ ] Open the (i) of Design with the mouse and with the keyboard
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
