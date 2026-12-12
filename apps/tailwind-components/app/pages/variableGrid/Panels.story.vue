<script setup lang="ts">
import { computed, ref } from "vue";
import type { ICell, IGridVariable, ITopic } from "../../../types/variableGrid";
import { cellKey } from "../../utils/variableGrid/cellKey";
import { selectionSummary } from "../../utils/variableGrid/selectionSummary";
import Button from "../../components/Button.vue";
import CartPanel from "../../components/variableGrid/CartPanel.vue";
import VariablePanel from "../../components/variableGrid/VariablePanel.vue";

const topics: ITopic[] = [{ name: "Diet" }, { name: "Body measures" }];
const variables: IGridVariable[] = [
  {
    table: { name: "Lifelines" },
    name: "bmi",
    label: "Body mass index",
    description: "Weight in kilograms divided by height in metres squared.",
    originalLanguageDescription:
      "Gewicht in kilogram gedeeld door lengte in meters in het kwadraat.",
    keywords: [{ name: "Body measures" }, { name: "Diet" }],
    permittedValues: [
      { value: "1", label: "Underweight" },
      { value: "2", label: "Healthy weight" },
    ],
    instruments: [{ name: "Physical examination" }],
  },
  {
    table: { name: "Lifelines" },
    name: "fruit",
    label: "Fruit servings per day",
    keywords: [{ name: "Diet" }],
  },
];
const collectionEvents = ["1A", "2A", "3A"];

const open = ref<"variable" | "cart">();
const shown = variables[0];

const cells: ICell[] = variables.flatMap((variable) =>
  collectionEvents.slice(0, 2).map((collectionEvent) => ({
    variable: { table: variable.table.name, name: variable.name },
    collectionEvent,
  }))
);
const selection = ref<ReadonlySet<string>>(new Set(cells.map(cellKey)));
const count = computed(
  () =>
    selectionSummary(selection.value, variables, collectionEvents).variables
      .length
);

function remove(removed: ICell[]) {
  const keys = new Set(removed.map(cellKey));
  selection.value = new Set([...selection.value].filter((k) => !keys.has(k)));
}
</script>

<template>
  <div class="flex items-center gap-4">
    <Button
      type="outline"
      label="Show variable"
      aria-haspopup="dialog"
      @click="open = 'variable'"
    />
    <Button
      type="outline"
      :label="`Show cart (${count})`"
      aria-haspopup="dialog"
      @click="open = 'cart'"
    />
  </div>

  <VariablePanel
    :visible="open === 'variable'"
    :variable="shown"
    variableUrl="https://example.org/variables/bmi"
    @update:visible="open = $event ? 'variable' : undefined"
  />
  <CartPanel
    :visible="open === 'cart'"
    :selection="selection"
    :variables="variables"
    :topics="topics"
    :collectionEvents="collectionEvents"
    @update:visible="open = $event ? 'cart' : undefined"
    @remove="remove"
    @clear="selection = new Set()"
  />
</template>
