<script setup lang="ts">
import { computed } from "vue";
import type { IRow } from "../../../../../metadata-utils/src/types";
import { titleText } from "../../../utils/displayUtils";

const props = defineProps<{
  row: IRow;
  template: string;
  linkTo?: (row: IRow) => string;
  rowClick?: (row: IRow) => void;
  linkClass: string;
}>();

const text = computed(() => titleText(props.row, props.template));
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
