<template>
  <li
    ref="li"
    role="option"
    class="group/item flex justify-start items-center gap-3 h-input pl-3 py-1 bg-input border-b-[1px] last:border-b-0 hover:cursor-pointer hover:bg-input-focused focus:bg-input-focused hover:text-input-focused focus:text-input-focused"
    :class="{
      'text-input': !isSelected,
      'bg-input-checked text-input-checked': isSelected,
    }"
    :aria-selected="isSelected"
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
    <span>{{ label }}</span>
    <span
      v-if="secondary"
      class="shrink-0 whitespace-nowrap text-body-sm text-input-description group-hover/item:text-[color:inherit] group-focus/item:text-[color:inherit]"
      :class="{ '!text-[color:inherit]': isSelected }"
      >{{ secondary }}</span
    >
    <CustomTooltip
      v-if="description"
      label="Read more"
      hoverColor="none"
      :content="description"
      class="[&_button]:text-input-description group-hover/item:[&_button]:text-[color:inherit] group-focus/item:[&_button]:text-[color:inherit]"
      :class="{ '[&_button]:!text-[color:inherit]': isSelected }"
      @click.stop
      @keydown.stop
    />
  </li>
</template>

<script lang="ts" setup>
import { useTemplateRef } from "vue";
import BaseIcon from "../../BaseIcon.vue";
import CustomTooltip from "../../CustomTooltip.vue";
import InputCheckboxIcon from "../CheckboxIcon.vue";

defineProps<{
  isSelected?: boolean;
  multiple?: boolean;
  label: string;
  secondary?: string;
  description?: string;
}>();

const li = useTemplateRef<HTMLLIElement>("li");
defineExpose({
  li,
});
</script>
