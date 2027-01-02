<script setup lang="ts">
import { onClickOutside, useEventListener } from "@vueuse/core";
import { computed, ref, useId } from "vue";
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

const root = ref<HTMLElement | null>(null);
const openLabel = ref<string>();
const truncated = ref(new Set<string>());
const panelPrefix = useId();

function noteTruncation(badge: IColumnBadge, event: Event) {
  const value = (event.currentTarget as HTMLElement).querySelector(
    ".badge-value"
  );
  if (value && value.scrollWidth > value.clientWidth) {
    truncated.value.add(badge.label);
  }
}

function canOpen(badge: IColumnBadge): boolean {
  return truncated.value.has(badge.label);
}

function isOpen(badge: IColumnBadge): boolean {
  return openLabel.value === badge.label;
}

function panelId(label: string): string {
  return `${panelPrefix}-${label.replaceAll(" ", "-")}`;
}

function toggle(badge: IColumnBadge) {
  if (isOpen(badge)) {
    openLabel.value = undefined;
  } else if (canOpen(badge)) {
    openLabel.value = badge.label;
  }
}

function closeUnlessSelecting() {
  if (!window.getSelection()?.toString()) {
    openLabel.value = undefined;
  }
}

function closeAndRefocus() {
  if (!openLabel.value) {
    return;
  }
  const button = root.value?.querySelector<HTMLElement>(
    `[aria-controls="${panelId(openLabel.value)}"]`
  );
  openLabel.value = undefined;
  button?.focus();
}

onClickOutside(root, () => {
  openLabel.value = undefined;
});
useEventListener("keydown", (event: KeyboardEvent) => {
  if (event.key === "Escape") {
    closeAndRefocus();
  }
});

const BADGE_STYLES: Record<IColumnBadge["kind"], string> = {
  type: "bg-button-filter text-button-filter font-bold",
  key: "bg-button-primary text-button-primary font-bold",
  setting: "border border-input text-title-contrast",
};
</script>

<template>
  <ul ref="root" class="flex flex-wrap items-center gap-1.5">
    <li
      v-for="badge in badges"
      :key="badge.label"
      class="relative max-w-full text-body-xs"
    >
      <component
        :is="badge.value ? 'button' : 'span'"
        :type="badge.value ? 'button' : undefined"
        class="inline-flex items-center gap-1 max-w-full px-2.5 py-0.5 rounded-full whitespace-nowrap text-left"
        :class="[
          BADGE_STYLES[badge.kind],
          canOpen(badge) ? 'cursor-pointer' : 'cursor-default',
        ]"
        :aria-expanded="canOpen(badge) ? isOpen(badge) : undefined"
        :aria-controls="canOpen(badge) ? panelId(badge.label) : undefined"
        @pointerenter="noteTruncation(badge, $event)"
        @focus="noteTruncation(badge, $event)"
        @click="toggle(badge)"
      >
        <span class="shrink-0">{{ labelOf(badge) }}</span>
        <template v-if="badge.value">
          <BaseIcon
            v-if="badge.kind === 'type'"
            name="arrow-right"
            :width="12"
            class="shrink-0"
          />
          <span v-if="badge.kind === 'type'" class="sr-only">to</span>
          <span
            class="badge-value truncate max-w-48"
            :class="{ 'font-mono': badge.kind === 'setting' }"
            :title="badge.value"
          >
            {{ badge.value }}
          </span>
        </template>
      </component>
      <div
        v-if="isOpen(badge)"
        :id="panelId(badge.label)"
        class="absolute left-0 top-0 z-10 flex items-start gap-1 w-max max-w-[min(40rem,80vw)] px-2.5 py-1.5 rounded-base shadow-primary cursor-pointer"
        :class="[
          BADGE_STYLES[badge.kind],
          { 'bg-content': badge.kind === 'setting' },
        ]"
        @click="closeUnlessSelecting"
      >
        <span class="shrink-0">{{ labelOf(badge) }}</span>
        <BaseIcon
          v-if="badge.kind === 'type'"
          name="arrow-right"
          :width="12"
          class="shrink-0 mt-0.5"
        />
        <span
          class="whitespace-pre-wrap [overflow-wrap:anywhere]"
          :class="{ 'font-mono': badge.kind === 'setting' }"
        >
          {{ badge.value }}
        </span>
      </div>
    </li>
  </ul>
</template>
