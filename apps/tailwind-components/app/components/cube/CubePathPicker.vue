<script setup lang="ts">
import { onMounted, ref, useTemplateRef } from "vue";
import {
  matchingPaths,
  type IDimensionPath,
} from "../../utils/cube/dimensionNodes";
import InputListbox from "../input/Listbox.vue";

defineProps<{ id: string; label: string; paths: IDimensionPath[] }>();

const emit = defineEmits<{ pick: [path: string[]]; close: [] }>();

const searchTerm = ref("");
const listbox = useTemplateRef<{ open: () => void }>("listbox");

onMounted(() => listbox.value?.open());
</script>

<template>
  <div class="w-64 max-w-full font-normal">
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
</template>
