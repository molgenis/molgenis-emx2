<script setup lang="ts">
import { useEventListener } from "@vueuse/core";
import { computed, nextTick, ref, useId, useTemplateRef } from "vue";
import type { IDashboardPanel } from "../../../types/dashboard";
import { canBeChart } from "../../utils/dashboard/panel";
import BaseIcon from "../BaseIcon.vue";

export type PanelView = "chart" | "table";

interface IDashboardPanelControls {
  panel: IDashboardPanel;
  title: string;
  ready?: boolean;
}

const props = withDefaults(defineProps<IDashboardPanelControls>(), {
  ready: true,
});

const emit = defineEmits<{
  move: [event: PointerEvent];
  view: [view: PanelView];
  hideEmpty: [on: boolean];
  showQuery: [];
  remove: [];
}>();

const uid = useId();
const reasonId = `${uid}-chart-reason`;
const menuId = `${uid}-menu`;
const CHART_REASON =
  "A chart shows one dimension. Remove the other dimensions to switch back to a chart.";

const toggle = useTemplateRef<HTMLButtonElement>("toggle");
const menuElement = useTemplateRef<HTMLElement>("menuElement");
const menu = ref<{ top: string; right: string } | null>(null);
const dismissed = ref(false);

const switchable = computed(() => props.ready && props.panel.kind !== "count");
const table = computed(() => props.panel.kind === "pivot");
const chartAllowed = computed(
  () => props.panel.kind !== "pivot" || canBeChart(props.panel)
);
const hideEmptyOn = computed(
  () => props.panel.kind === "pivot" && props.panel.hideEmpty === true
);

const BUTTON =
  "h-button-tiny px-3 text-heading-sm border border-theme first:rounded-l-base last:rounded-r-base";
const PRESSED = "bg-button-primary text-button-primary font-bold";
const IDLE = "bg-content text-button-text hover:bg-hover";
const BLOCKED = "bg-content text-button-text-disabled cursor-not-allowed";

function chooseChart() {
  if (!chartAllowed.value) return;
  emit("view", "chart");
}

const items = () =>
  Array.from(
    menuElement.value?.querySelectorAll<HTMLElement>(
      '[role="menuitem"], [role="menuitemcheckbox"]'
    ) ?? []
  );

async function openMenu() {
  const box = toggle.value?.getBoundingClientRect();
  if (!box) return;
  menu.value = {
    top: `${box.bottom}px`,
    right: `${window.innerWidth - box.right}px`,
  };
  await nextTick();
  items()[0]?.focus();
}

function closeMenu(returnFocus: boolean) {
  menu.value = null;
  if (returnFocus) toggle.value?.focus();
}

function toggleMenu() {
  if (menu.value) closeMenu(true);
  else openMenu();
}

function choose(action: () => void) {
  closeMenu(false);
  action();
}

function onMenuKey(event: KeyboardEvent) {
  const list = items();
  const at = list.indexOf(document.activeElement as HTMLElement);
  if (event.key === "Escape") closeMenu(true);
  else if (event.key === "ArrowDown") list[(at + 1) % list.length]?.focus();
  else if (event.key === "ArrowUp") {
    list[(at - 1 + list.length) % list.length]?.focus();
  } else if (event.key === "Tab") closeMenu(false);
  else return;
  if (event.key !== "Tab") event.preventDefault();
}

useEventListener(document, "pointerdown", (event: PointerEvent) => {
  const target = event.target as Element | null;
  if (
    menu.value &&
    !target?.closest(`#${CSS.escape(menuId)}, [data-panel-menu]`)
  ) {
    closeMenu(false);
  }
});
</script>

<template>
  <span
    data-move-handle
    title="Drag to move"
    class="cursor-grab touch-none p-1"
    aria-hidden="true"
    @pointerdown.prevent="emit('move', $event)"
  >
    <BaseIcon name="drag" :width="16" />
  </span>

  <div
    v-if="switchable"
    role="group"
    data-view-switch
    :aria-label="`View of ${title}`"
    class="inline-flex"
  >
    <span class="group relative inline-flex">
      <button
        type="button"
        data-view="chart"
        :class="[BUTTON, table ? (chartAllowed ? IDLE : BLOCKED) : PRESSED]"
        :aria-pressed="!table"
        :aria-disabled="chartAllowed ? undefined : 'true'"
        :aria-describedby="chartAllowed ? undefined : reasonId"
        @pointerenter="dismissed = false"
        @focus="dismissed = false"
        @keydown.esc="dismissed = true"
        @click="chooseChart"
      >
        Chart
      </button>
      <span
        v-if="!chartAllowed"
        :id="reasonId"
        role="tooltip"
        data-chart-reason
        class="absolute left-0 top-full z-30 mt-1 hidden w-56 rounded-base border bg-dropdown p-2 text-body-sm text-dropdown shadow-md group-hover:block group-focus-within:block"
        :class="{ '!hidden': dismissed }"
        >{{ CHART_REASON }}</span
      >
    </span>
    <button
      type="button"
      data-view="table"
      :class="[BUTTON, table ? PRESSED : IDLE]"
      :aria-pressed="table"
      @click="emit('view', 'table')"
    >
      Table
    </button>
  </div>

  <button
    v-if="ready"
    ref="toggle"
    type="button"
    data-panel-menu
    class="flex h-button-tiny aspect-square items-center justify-center text-button-text hover:bg-hover"
    :aria-label="`Panel options for ${title}`"
    aria-haspopup="menu"
    :aria-expanded="menu !== null"
    :aria-controls="menu ? menuId : undefined"
    @click="toggleMenu"
    @keydown.down.prevent="!menu && openMenu()"
  >
    <span aria-hidden="true" class="text-heading-lg leading-none">⋯</span>
  </button>

  <Teleport to="body">
    <div
      v-if="menu"
      :id="menuId"
      ref="menuElement"
      role="menu"
      :aria-label="`Panel options for ${title}`"
      class="fixed z-30 min-w-56 rounded-base border bg-dropdown py-1 text-dropdown shadow-md"
      :style="{ top: menu.top, right: menu.right }"
      @keydown="onMenuKey"
    >
      <button
        v-if="panel.kind === 'pivot'"
        type="button"
        role="menuitemcheckbox"
        data-menu="hide-empty"
        :aria-checked="hideEmptyOn"
        class="block w-full px-4 py-2 text-left text-heading-sm hover:bg-hover focus:bg-hover"
        @click="choose(() => emit('hideEmpty', !hideEmptyOn))"
      >
        Hide empty rows and columns
      </button>
      <button
        type="button"
        role="menuitem"
        data-menu="show-query"
        class="block w-full px-4 py-2 text-left text-heading-sm hover:bg-hover focus:bg-hover"
        @click="choose(() => emit('showQuery'))"
      >
        Show query
      </button>
      <button
        type="button"
        role="menuitem"
        data-menu="remove"
        class="block w-full px-4 py-2 text-left text-heading-sm hover:bg-hover focus:bg-hover"
        @click="choose(() => emit('remove'))"
      >
        Remove panel
      </button>
    </div>
  </Teleport>
</template>
