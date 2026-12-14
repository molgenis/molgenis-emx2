<script setup lang="ts">
import type { CubeOrder } from "../../../types/cube";
import { OFFERED_ORDERS } from "../../utils/cube/panel";

const ORDER_TEXT: Record<CubeOrder, string> = {
  count: "Count",
  ontology: "Ontology",
  label: "Label",
};

defineProps<{ id: string }>();
const order = defineModel<CubeOrder>({ required: true });
</script>

<template>
  <label :for="id" class="flex items-center gap-2">
    Order
    <select
      :id="id"
      v-model="order"
      class="border border-theme rounded-3px bg-content px-2 py-1 text-record-value"
    >
      <option v-for="offered in OFFERED_ORDERS" :key="offered" :value="offered">
        {{ ORDER_TEXT[offered] }}
      </option>
    </select>
  </label>
</template>
