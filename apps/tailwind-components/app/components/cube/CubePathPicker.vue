<script setup lang="ts">
import { ref, useTemplateRef, watch } from "vue";
import {
  matchingPaths,
  type IDimensionPath,
} from "../../utils/cube/dimensionNodes";
import Button from "../Button.vue";
import InputListbox from "../input/Listbox.vue";

defineProps<{
  id: string;
  header: string;
  label: string;
  icon: string;
  iconOnly: boolean;
  picking: boolean;
  busy?: boolean;
  paths: IDimensionPath[];
}>();

const emit = defineEmits<{
  start: [];
  pick: [path: string[]];
  close: [];
}>();

const searchTerm = ref("");
const listbox = useTemplateRef<{ open: () => void }>("listbox");

watch(listbox, (shown) => shown?.open(), { flush: "post" });
</script>

<template>
  <div v-if="picking" class="w-64 max-w-full font-normal">
    <label :for="id" class="sr-only">{{ label }}</label>
    <InputListbox
      :id="id"
      ref="listbox"
      v-model:search="searchTerm"
      enableSearch
      teleport
      placeholder="Pick a dimension"
      :options="matchingPaths(paths, searchTerm)"
      :modelValue="null"
      @update:modelValue="(option) => option && emit('pick', option.path)"
      @close="emit('close')"
    />
  </div>
  <Button
    v-else
    type="text"
    size="tiny"
    :icon="icon"
    :iconOnly="iconOnly"
    :label="label"
    :disabled="busy"
    :data-header="header"
    @click="emit('start')"
  />
</template>
