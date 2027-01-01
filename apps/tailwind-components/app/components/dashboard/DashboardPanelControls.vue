<script setup lang="ts">
import { useEventListener } from "@vueuse/core";
import { computed, nextTick, ref, useId, useTemplateRef } from "vue";
import type { IDashboardPanel } from "../../../types/dashboard";
import { canBeChart, isCountView } from "../../utils/dashboard/panel";
import { NONE_LABEL } from "../../utils/dashboard/dimension";
import BaseIcon from "../BaseIcon.vue";

export type PanelView = "chart" | "table" | "count";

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
  hideNone: [on: boolean];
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
const current = computed<PanelView>(() =>
  isCountView(props.panel)
    ? "count"
    : props.panel.kind === "pivot"
    ? "table"
    : "chart"
);
const views = computed(() =>
  (["chart", "table", "count"] as const).filter(
    (view) => view !== current.value
  )
);
const chartAllowed = computed(
  () => props.panel.kind !== "pivot" || canBeChart(props.panel)
);
const tableView = computed(
  () => props.panel.kind === "pivot" && current.value === "table"
);
const subtotalsAvailable = computed(
  () =>
    props.panel.kind === "pivot" &&
    tableView.value &&
    props.panel.rows.length >= 2
);
const subtotalsOn = computed(
  () => props.panel.kind !== "pivot" || props.panel.hideSubtotals !== true
);
const noneHidden = computed(
  () => props.panel.kind !== "count" && props.panel.hideNone === true
);
const hideEmptyOn = computed(
  () => props.panel.kind === "pivot" && props.panel.hideEmpty === true
);

function chooseView(view: PanelView) {
  if (view === "chart" && !chartAllowed.value) return;
  choose(() => emit("view", view));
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
          v-for="view in views"
          :key="view"
          type="button"
          role="menuitem"
          :data-menu="`view-${view}`"
          :aria-disabled="
            view === 'chart' && !chartAllowed ? 'true' : undefined
          "
          :aria-describedby="
            view === 'chart' && !chartAllowed ? reasonId : undefined
          "
          class="block w-full px-4 py-2 text-left text-heading-sm hover:bg-hover focus:bg-hover"
          :class="{
            'cursor-not-allowed text-button-text-disabled':
              view === 'chart' && !chartAllowed,
          }"
          @click="chooseView(view)"
        >
          Show as {{ view }}
          <span
            v-if="view === 'chart' && !chartAllowed"
            :id="reasonId"
            data-chart-reason
            class="block text-body-xs"
            >{{ CHART_REASON }}</span
          >
        </button>
        <div role="separator" class="my-1 border-t border-t-theme"></div>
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
        v-if="tableView"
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
        v-if="panel.kind !== 'count'"
        type="button"
        role="menuitem"
        data-menu="hide-none"
        class="block w-full px-4 py-2 text-left text-heading-sm hover:bg-hover focus:bg-hover"
        @click="choose(() => emit('hideNone', !noneHidden))"
      >
        {{ noneHidden ? `Show ${NONE_LABEL}` : `Hide ${NONE_LABEL}` }}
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
