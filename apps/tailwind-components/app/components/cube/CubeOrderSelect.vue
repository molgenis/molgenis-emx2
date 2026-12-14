<script setup lang="ts">
import type { CubeOrder } from "../../../types/cube";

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
      <option value="count">Count</option>
      <option value="label">Label</option>
    </select>
  </label>
</template>
