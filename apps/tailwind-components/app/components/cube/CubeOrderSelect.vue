<script setup lang="ts">
import { computed } from "vue";
import type { CubeOrder } from "../../../types/cube";
import { OFFERED_ORDERS } from "../../utils/cube/panel";
import InputListbox from "../input/Listbox.vue";

interface IOrderOption {
  value: CubeOrder;
  label: string;
}

const ORDER_TEXT: Record<CubeOrder, string> = {
  count: "Count",
  ontology: "Ontology",
  label: "Label",
};

const options: IOrderOption[] = OFFERED_ORDERS.map((value) => ({
  value,
  label: ORDER_TEXT[value],
}));

defineProps<{ id: string }>();
const order = defineModel<CubeOrder>({ required: true });

const selected = computed(
  () => options.find((option) => option.value === order.value) ?? null
);

function choose(option: IOrderOption | null | undefined) {
  if (option) order.value = option.value;
}
</script>

<template>
  <div class="flex items-center gap-2">
    <label :for="id">Order</label>
    <div class="w-36">
      <InputListbox
        :id="id"
        :options="options"
        :modelValue="selected"
        @update:modelValue="choose"
      />
    </div>
  </div>
</template>
