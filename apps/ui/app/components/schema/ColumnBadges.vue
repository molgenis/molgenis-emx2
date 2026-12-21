<script setup lang="ts">
import { computed } from "vue";
import BaseIcon from "../../../../tailwind-components/app/components/BaseIcon.vue";
import {
  columnBadges,
  type IColumnBadge,
  type IEditorColumn,
} from "../../util/schemaEditorUtils";

const props = defineProps<{
  column: IEditorColumn;
  schemaName?: string;
}>();

const badges = computed(() => columnBadges(props.column, props.schemaName));

function labelOf(badge: IColumnBadge): string {
  return badge.value && badge.kind === "setting"
    ? `${badge.label}:`
    : badge.label;
}

const BADGE_STYLES: Record<IColumnBadge["kind"], string> = {
  type: "bg-button-filter text-button-filter font-bold",
  key: "bg-button-primary text-button-primary font-bold",
  setting: "border border-input text-title-contrast",
};
</script>

<template>
  <ul class="flex flex-wrap items-center gap-1.5">
    <li
      v-for="badge in badges"
      :key="badge.label"
      class="inline-flex items-center gap-1 max-w-full rounded-full px-2.5 py-0.5 text-body-xs whitespace-nowrap"
      :class="BADGE_STYLES[badge.kind]"
    >
      <span>{{ labelOf(badge) }}</span>
      <template v-if="badge.value">
        <BaseIcon
          v-if="badge.kind === 'type'"
          name="arrow-right"
          :width="12"
          class="shrink-0"
        />
        <span v-if="badge.kind === 'type'" class="sr-only">to</span>
        <span
          class="truncate max-w-48"
          :class="{ 'font-mono': badge.kind === 'setting' }"
          :title="badge.value"
        >
          {{ badge.value }}
        </span>
      </template>
    </li>
  </ul>
</template>
