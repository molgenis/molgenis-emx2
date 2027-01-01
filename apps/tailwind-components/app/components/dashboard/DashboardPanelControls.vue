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
  subtotals: [on: boolean];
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

const viewable = computed(() => props.panel.kind !== "count");
const table = computed(() => props.panel.kind === "pivot");
const chartAllowed = computed(
  () => props.panel.kind !== "pivot" || canBeChart(props.panel)
);
const subtotalsAvailable = computed(
  () => props.panel.kind === "pivot" && props.panel.rows.length >= 2
);
const subtotalsOn = computed(
  () => props.panel.kind !== "pivot" || props.panel.hideSubtotals !== true
);
const hideEmptyOn = computed(
  () => props.panel.kind === "pivot" && props.panel.hideEmpty === true
);

function chooseView() {
  if (table.value && !chartAllowed.value) return;
  choose(() => emit("view", table.value ? "chart" : "table"));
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
    <BaseIcon name="more-vert" :width="18" />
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
      <template v-if="viewable">
        <button
          type="button"
          role="menuitem"
          data-menu="view"
          :aria-disabled="table && !chartAllowed ? 'true' : undefined"
          :aria-describedby="table && !chartAllowed ? reasonId : undefined"
          class="block w-full px-4 py-2 text-left text-heading-sm hover:bg-hover focus:bg-hover"
          :class="{
            'cursor-not-allowed text-button-text-disabled':
              table && !chartAllowed,
          }"
          @click="chooseView"
        >
          {{ table ? "Show as chart" : "Show as table" }}
          <span
            v-if="table && !chartAllowed"
            :id="reasonId"
            data-chart-reason
            class="block text-body-xs"
            >{{ CHART_REASON }}</span
          >
        </button>
        <div role="separator" class="my-1 border-t border-theme"></div>
      </template>
      <button
        v-if="subtotalsAvailable"
        type="button"
        role="menuitem"
        data-menu="subtotals"
        class="block w-full px-4 py-2 text-left text-heading-sm hover:bg-hover focus:bg-hover"
        @click="choose(() => emit('subtotals', !subtotalsOn))"
      >
        {{ subtotalsOn ? "Hide subtotals" : "Show subtotals" }}
      </button>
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
