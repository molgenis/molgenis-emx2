<script setup lang="ts">
import { computed, ref } from "vue";
import type { ICell, IGridVariable, ITopic } from "../../../types/variableGrid";
import { cellKey } from "../../utils/variableGrid/cellKey";
import { useSingleOpenPanel } from "../../composables/useSingleOpenPanel";
import Button from "../../components/Button.vue";
import CartButton from "../../components/variableGrid/CartButton.vue";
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

const { open, show, close } = useSingleOpenPanel<"variable" | "cart">();
const shown = variables[0];

const cells: ICell[] = variables.flatMap((variable) =>
  collectionEvents.slice(0, 2).map((collectionEvent) => ({
    variable: { table: variable.table.name, name: variable.name },
    collectionEvent,
  }))
);
const selection = ref<ReadonlySet<string>>(new Set(cells.map(cellKey)));
const count = computed(() => selection.value.size);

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
      @click="show('variable')"
    />
    <CartButton :count="count" @click="show('cart')" />
  </div>

  <VariablePanel
    :show="open === 'variable'"
    :variable="shown"
    variableUrl="https://example.org/variables/bmi"
    @close="close('variable')"
  />
  <CartPanel
    :show="open === 'cart'"
    :selection="selection"
    :variables="variables"
    :topics="topics"
    :collectionEvents="collectionEvents"
    @remove="remove"
    @clear="selection = new Set()"
    @close="close('cart')"
  />
</template>
