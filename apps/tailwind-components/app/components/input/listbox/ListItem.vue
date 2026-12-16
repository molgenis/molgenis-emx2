<template>
  <li
    ref="li"
    role="option"
    class="flex justify-start items-center gap-3 h-input pl-3 py-1 bg-input border-b-[1px] last:border-b-0 hover:cursor-pointer hover:bg-input-focused focus:bg-input-focused hover:text-input-focused focus:text-input-focused"
    :class="{
      'text-input': !isSelected,
      'bg-input-checked text-input-checked': isSelected,
    }"
    :aria-selected="isSelected"
    :aria-label="cells?.length ? label : undefined"
    :aria-describedby="cells?.length ? cellsId : undefined"
  >
    <InputCheckboxIcon
      v-if="multiple"
      aria-hidden="true"
      :checked="isSelected"
    />
    <BaseIcon
      v-else
      name="Check"
      class="fill-check invisible"
      :class="{
        '!visible': isSelected,
      }"
      :width="18"
    />
    <span
      v-if="cells?.length"
      class="grid gap-3 pr-3"
      :style="{
        gridTemplateColumns: `repeat(${cells.length + 1}, 12rem)`,
      }"
    >
      <span class="truncate" :title="label">{{ label }}</span>
      <span :id="cellsId" class="contents">
        <template v-for="(cell, index) in cells" :key="index">
          <span v-if="index" class="sr-only">, </span>
          <span class="truncate" :title="cell">{{ cell }}</span>
        </template>
      </span>
    </span>
    <span v-else>{{ label }}</span>
  </li>
</template>

<script lang="ts" setup>
import { useId, useTemplateRef } from "vue";
import BaseIcon from "../../BaseIcon.vue";
import InputCheckboxIcon from "../CheckboxIcon.vue";

defineProps<{
  isSelected?: boolean;
  multiple?: boolean;
  label: string;
  cells?: string[];
}>();

const cellsId = useId();
const li = useTemplateRef<HTMLLIElement>("li");
defineExpose({
  li,
});
</script>
