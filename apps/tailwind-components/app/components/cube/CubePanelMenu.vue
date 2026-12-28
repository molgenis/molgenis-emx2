<script setup lang="ts">
import { Dropdown as VDropdown } from "floating-vue";
import { ref, useId, useTemplateRef } from "vue";
import type { CubeOrder, ICubeLayout } from "../../../types/cube";
import { ORDER_LABELS } from "../../utils/cube/panel";
import BaseIcon from "../BaseIcon.vue";

interface CubePanelMenuProps {
  layout: ICubeLayout;
  first: boolean;
  last: boolean;
  view?: "chart" | "table";
  order?: CubeOrder;
  orders?: CubeOrder[];
  canChangeDimension?: boolean;
}

const HEIGHTS = [
  { value: "full", label: "Full" },
  { value: "half", label: "Half" },
] as const;
const WIDTHS = [
  { value: 1, label: "1 column" },
  { value: 2, label: "2 columns" },
  { value: 3, label: "3 columns" },
] as const;
const ITEM =
  "flex w-full items-center gap-3 text-left px-[15px] py-[10px] whitespace-nowrap text-title-contrast-pop hover:bg-button-secondary-hover disabled:text-disabled disabled:hover:bg-transparent disabled:cursor-not-allowed aria-checked:font-bold";

const props = defineProps<CubePanelMenuProps>();

const emit = defineEmits<{
  "update:layout": [layout: ICubeLayout];
  "update:view": [view: "chart" | "table"];
  "update:order": [order: CubeOrder];
  changeDimension: [];
  move: [direction: -1 | 1];
  remove: [];
}>();

const uid = useId();
const shown = ref(false);
const trigger = useTemplateRef<HTMLButtonElement>("trigger");
const menu = useTemplateRef<HTMLElement>("menu");

const items = () =>
  [
    ...(menu.value?.querySelectorAll<HTMLButtonElement>("[role^=menuitem]") ??
      []),
  ].filter((button) => !button.disabled);

function focusFirst() {
  items()[0]?.focus();
}

function choose(hide: () => void, action: () => void) {
  hide();
  trigger.value?.focus();
  action();
}

function onKeydown(event: KeyboardEvent, hide: () => void) {
  if (event.key === "Escape") {
    event.preventDefault();
    hide();
    trigger.value?.focus();
    return;
  }
  const enabled = items();
  const at = enabled.findIndex((button) => button === document.activeElement);
  const step: Record<string, number> = { ArrowDown: 1, ArrowUp: -1 };
  if (event.key === "Home") enabled[0]?.focus();
  else if (event.key === "End") enabled.at(-1)?.focus();
  else if (event.key in step) {
    enabled.at((at + step[event.key]!) % enabled.length)?.focus();
  } else return;
  event.preventDefault();
}
</script>

<template>
  <VDropdown
    v-model:shown="shown"
    :distance="4"
    placement="bottom-end"
    :triggers="['click']"
    @apply-show="focusFirst"
  >
    <button
      ref="trigger"
      type="button"
      class="flex h-button-small w-button-small items-center justify-center text-button-text hover:bg-hover"
      data-panel-options
      aria-haspopup="menu"
      :aria-expanded="shown"
    >
      <BaseIcon name="more-vert" :width="18" />
      <span class="sr-only">Panel options</span>
    </button>
    <template #popper="{ hide }">
      <div
        ref="menu"
        role="menu"
        aria-label="Panel options"
        class="bg-form p-[10px] min-w-[200px] border border-form"
        @keydown="onKeydown($event, hide)"
      >
        <button
          v-if="view"
          type="button"
          role="menuitem"
          tabindex="-1"
          :class="ITEM"
          @click="
            choose(hide, () =>
              emit('update:view', view === 'chart' ? 'table' : 'chart')
            )
          "
        >
          {{ view === "chart" ? "Show table" : "Show chart" }}
        </button>
        <button
          v-if="canChangeDimension"
          type="button"
          role="menuitem"
          tabindex="-1"
          :class="ITEM"
          @click="choose(hide, () => emit('changeDimension'))"
        >
          Change dimension
        </button>
        <div
          v-if="order && orders?.length"
          role="group"
          :aria-labelledby="`${uid}-order`"
        >
          <span :id="`${uid}-order`" class="block px-[15px] pt-2 text-sm"
            >Order</span
          >
          <button
            v-for="value in orders"
            :key="value"
            type="button"
            role="menuitemradio"
            tabindex="-1"
            :class="ITEM"
            :aria-checked="order === value"
            @click="choose(hide, () => emit('update:order', value))"
          >
            {{ ORDER_LABELS[value] }}
          </button>
        </div>
        <button
          type="button"
          role="menuitem"
          tabindex="-1"
          :class="ITEM"
          :disabled="first"
          @click="choose(hide, () => emit('move', -1))"
        >
          Move earlier
        </button>
        <button
          type="button"
          role="menuitem"
          tabindex="-1"
          :class="ITEM"
          :disabled="last"
          @click="choose(hide, () => emit('move', 1))"
        >
          Move later
        </button>
        <div role="group" :aria-labelledby="`${uid}-height`">
          <span :id="`${uid}-height`" class="block px-[15px] pt-2 text-sm"
            >Height</span
          >
          <button
            v-for="{ value, label } in HEIGHTS"
            :key="value"
            type="button"
            role="menuitemradio"
            tabindex="-1"
            :class="ITEM"
            :aria-checked="props.layout.height === value"
            @click="
              choose(hide, () =>
                emit('update:layout', { ...props.layout, height: value })
              )
            "
          >
            {{ label }}
          </button>
        </div>
        <div role="group" :aria-labelledby="`${uid}-width`">
          <span :id="`${uid}-width`" class="block px-[15px] pt-2 text-sm"
            >Width</span
          >
          <button
            v-for="{ value, label } in WIDTHS"
            :key="value"
            type="button"
            role="menuitemradio"
            tabindex="-1"
            :class="ITEM"
            :aria-checked="props.layout.width === value"
            @click="
              choose(hide, () =>
                emit('update:layout', { ...props.layout, width: value })
              )
            "
          >
            {{ label }}
          </button>
        </div>
        <button
          type="button"
          role="menuitem"
          tabindex="-1"
          :class="ITEM"
          @click="choose(hide, () => emit('remove'))"
        >
          Remove panel
        </button>
      </div>
    </template>
  </VDropdown>
</template>
