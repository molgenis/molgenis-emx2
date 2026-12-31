<script setup lang="ts">
import type { IRow } from "../../../../../metadata-utils/src/types";

defineProps<{
  row: IRow;
  text: string;
  linkTo?: (row: IRow) => string;
  rowClick?: (row: IRow) => void;
  linkClass: string;
}>();
</script>

<template>
  <NuxtLink v-if="text && linkTo" :to="linkTo(row)" :class="linkClass">
    {{ text }}
  </NuxtLink>
  <button
    v-else-if="text && rowClick"
    type="button"
    class="text-left hover:cursor-pointer"
    :class="linkClass"
    @click="rowClick(row)"
  >
    {{ text }}
  </button>
  <template v-else>{{ text }}</template>
</template>
