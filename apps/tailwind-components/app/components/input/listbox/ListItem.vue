<template>
  <li
    :id="id"
    ref="li"
    role="option"
    class="group/item flex justify-start items-center gap-3 min-h-input pl-3 py-1 bg-input border-b-[1px] last:border-b-0 hover:cursor-pointer hover:bg-input-focused focus:bg-input-focused hover:text-input-focused focus:text-input-focused"
    :class="{
      'text-input': !isSelected,
      'bg-input-checked text-input-checked': isSelected,
    }"
    :aria-selected="isSelected"
    :aria-labelledby="describedBy ? `${id}-label` : undefined"
    :aria-describedby="describedBy"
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
    <div class="flex flex-col">
      <span :id="`${id}-label`">{{ label }}</span>
      <span
        v-if="description"
        :id="`${id}-description`"
        class="sr-only group-hover/item:not-sr-only group-focus/item:not-sr-only text-body-sm"
        :class="muted"
        >{{ description }}</span
      >
    </div>
    <span
      v-if="secondary"
      :id="`${id}-secondary`"
      class="shrink-0 whitespace-nowrap text-body-sm"
      :class="muted"
      >{{ secondary }}</span
    >
    <CustomTooltip
      v-if="description"
      aria-hidden="true"
      class="cue"
      label=""
      hoverColor="none"
      :content="description"
      @click.stop
      @keydown.stop
    />
  </li>
</template>

<script lang="ts" setup>
import { computed, useTemplateRef } from "vue";
import BaseIcon from "../../BaseIcon.vue";
import CustomTooltip from "../../CustomTooltip.vue";
import InputCheckboxIcon from "../CheckboxIcon.vue";

const props = defineProps<{
  id?: string;
  isSelected?: boolean;
  multiple?: boolean;
  label: string;
  secondary?: string;
  description?: string;
}>();

const describedBy = computed(() => {
  const ids = [
    props.secondary && `${props.id}-secondary`,
    props.description && `${props.id}-description`,
  ].filter(Boolean);
  return ids.length ? ids.join(" ") : undefined;
});

const muted = computed(() => [
  props.isSelected ? "text-input-checked" : "text-input-description",
  "group-hover/item:text-input-focused",
  "group-focus/item:text-input-focused",
]);

const li = useTemplateRef<HTMLLIElement>("li");
defineExpose({
  li,
});
</script>

<style scoped>
.cue :deep(button) {
  color: var(--text-color-input-description);
}
li:hover .cue :deep(button),
li:focus .cue :deep(button),
li[aria-selected="true"] .cue :deep(button) {
  color: inherit;
}
</style>
