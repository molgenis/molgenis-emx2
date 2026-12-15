<script setup lang="ts">
import { useResizeObserver } from "@vueuse/core";
import { computed, nextTick, ref, watch } from "vue";
import type {
  IPivotColumn,
  IPivotRow,
  IPivotTotals,
} from "../../utils/cube/pivot";
import Button from "../Button.vue";

interface IPivotTable {
  id: string;
  caption: string;
  rowHeader: string;
  levels?: string[];
  columns: IPivotColumn[];
  rows: IPivotRow[];
  totals?: IPivotTotals | null;
}

const props = withDefaults(defineProps<IPivotTable>(), {
  totals: null,
  levels: () => [],
});

const emit = defineEmits<{
  selectRow: [key: string];
  selectColumn: [key: string];
  toggleRow: [key: string];
  zoomRow: [key: string];
  backRow: [key: string];
  zoomColumn: [key: string];
  removeLevel: [index: number];
}>();

const EMPTY = "–";

const hideEmpty = ref(false);
const menu = ref<string | null>(null);

const visibleColumns = computed(() =>
  props.columns.flatMap((column, index) =>
    hideEmpty.value &&
    props.rows.every((row) => row.control || row.cells[index] === null)
      ? []
      : [{ column, index }]
  )
);

const visibleRows = computed(() =>
  hideEmpty.value
    ? props.rows.filter(
        (row) => row.control || row.cells.some((cell) => cell !== null)
      )
    : props.rows
);

const menuId = (kind: "row" | "column" | "level", key: string) =>
  `${props.id}-${kind}-${key}`.replace(/[^\w-]/g, "_");

const isOpen = (kind: "row" | "column" | "level", key: string) =>
  menu.value === menuId(kind, key);

const controls = (kind: "row" | "column" | "level", key: string) =>
  isOpen(kind, key) ? menuId(kind, key) : undefined;

function toggleMenu(id: string) {
  menu.value = menu.value === id ? null : id;
}

const scroller = ref<HTMLElement | null>(null);
const hidden = ref({ left: false, right: false });

function measure() {
  const el = scroller.value;
  if (!el) return;
  hidden.value = {
    left: el.scrollLeft > 0,
    right: el.scrollLeft + el.clientWidth < el.scrollWidth - 1,
  };
}

useResizeObserver(scroller, measure);
watch([visibleRows, visibleColumns], () => nextTick(measure));

const fadeEdges = computed(
  () =>
    (["left", "right"] as const)
      .filter((edge) => hidden.value[edge])
      .join(" ") || undefined
);

const fade = computed(() => {
  const { left, right } = hidden.value;
  if (!left && !right) return undefined;
  const mask = `linear-gradient(to right, ${
    left ? "transparent, black 3rem" : "black"
  }, ${right ? "black calc(100% - 3rem), transparent" : "black"})`;
  return { maskImage: mask, WebkitMaskImage: mask };
});

function closeMenu(id: string) {
  menu.value = null;
  document.getElementById(`${id}-trigger`)?.focus();
}
</script>

<template>
  <div class="text-record-value">
    <label class="flex items-center gap-2 mb-2">
      <input v-model="hideEmpty" type="checkbox" />
      Hide empty rows and columns
    </label>
    <div
      ref="scroller"
      class="overflow-x-auto"
      :style="fade"
      :data-fade="fadeEdges"
      :tabindex="hidden.left || hidden.right ? 0 : undefined"
      role="region"
      :aria-label="caption"
      @scroll="measure"
    >
      <table class="w-full text-left border-collapse">
        <caption class="sr-only">
          {{
            caption
          }}
        </caption>
        <thead>
          <tr>
            <th
              scope="col"
              class="p-2 border border-theme text-record-label align-top"
              @keydown.esc="closeMenu(menuId('level', 'add'))"
            >
              {{ rowHeader }}
              <ol v-if="levels.length" class="font-normal text-record-value">
                <li
                  v-for="(level, index) in levels"
                  :key="index"
                  class="flex items-center gap-1"
                >
                  {{ level }}
                  <Button
                    v-if="levels.length > 1"
                    type="text"
                    size="tiny"
                    icon="cross"
                    iconOnly
                    :label="`Remove level ${level}`"
                    @click="emit('removeLevel', index)"
                  />
                </li>
              </ol>
              <template v-if="$slots.pick">
                <Button
                  :id="`${menuId('level', 'add')}-trigger`"
                  type="text"
                  size="tiny"
                  icon="plus"
                  label="Add level"
                  aria-haspopup="true"
                  :aria-expanded="isOpen('level', 'add')"
                  :aria-controls="controls('level', 'add')"
                  @click="toggleMenu(menuId('level', 'add'))"
                />
                <div
                  v-if="isOpen('level', 'add')"
                  :id="menuId('level', 'add')"
                  class="mt-1 font-normal"
                >
                  <slot
                    name="pick"
                    :close="() => closeMenu(menuId('level', 'add'))"
                  />
                </div>
              </template>
            </th>
            <th
              v-for="{ column } in visibleColumns"
              :key="column.key"
              scope="col"
              class="p-2 border border-theme align-top whitespace-nowrap"
              :class="{ 'bg-hover': column.selected }"
              @keydown.esc="closeMenu(menuId('column', column.key))"
            >
              <template v-if="column.selectable">
                <button
                  :id="`${menuId('column', column.key)}-trigger`"
                  type="button"
                  class="text-link hover:underline focus-visible:underline text-left"
                  :class="{ 'font-bold': column.selected }"
                  aria-haspopup="true"
                  :aria-expanded="isOpen('column', column.key)"
                  :aria-controls="controls('column', column.key)"
                  @click="toggleMenu(menuId('column', column.key))"
                >
                  {{ column.label }}
                  <span v-if="column.selected" class="sr-only">(selected)</span>
                </button>
                <div
                  v-if="isOpen('column', column.key)"
                  :id="menuId('column', column.key)"
                  class="mt-1 flex flex-col items-start"
                >
                  <button
                    type="button"
                    class="text-link hover:underline focus-visible:underline"
                    @click="emit('selectColumn', column.key)"
                  >
                    {{ column.selected ? "Remove selection" : "Select" }}
                  </button>
                </div>
              </template>
              <button
                v-else-if="column.zoom"
                type="button"
                data-zoom
                class="text-link hover:underline focus-visible:underline text-left"
                @click="emit('zoomColumn', column.key)"
              >
                {{ column.label }}
                <span class="sr-only">Show the next 10</span>
              </button>
              <span v-else>
                {{ column.label }}
                <span
                  v-if="column.hint"
                  class="block text-sm whitespace-normal max-w-48"
                  >{{ column.hint }}</span
                >
              </span>
            </th>
            <th
              v-if="totals"
              scope="col"
              class="p-2 border border-theme text-record-label"
            >
              Total
            </th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="row in visibleRows" :key="row.key">
            <th
              scope="row"
              class="p-2 border border-theme align-top font-normal"
              :class="{ 'bg-hover': row.selected }"
              :style="{ paddingLeft: `${0.5 + row.depth * 1.5}rem` }"
              @keydown.esc="closeMenu(menuId('row', row.key))"
            >
              <div class="flex items-start gap-1">
                <Button
                  v-if="row.open !== null"
                  type="text"
                  size="tiny"
                  iconOnly
                  :icon="row.open ? 'caret-down' : 'caret-right'"
                  :label="`${row.open ? 'Collapse' : 'Expand'} ${row.label}`"
                  :aria-expanded="row.open"
                  @click="emit('toggleRow', row.key)"
                />
                <Button
                  v-if="row.selectable"
                  :id="`${menuId('row', row.key)}-trigger`"
                  type="text"
                  size="tiny"
                  class="text-left"
                  :label="row.label"
                  :class="{ 'font-bold': row.selected }"
                  aria-haspopup="true"
                  :aria-expanded="isOpen('row', row.key)"
                  :aria-controls="controls('row', row.key)"
                  @click="toggleMenu(menuId('row', row.key))"
                >
                  <span v-if="row.selected" class="sr-only">(selected)</span>
                </Button>
                <Button
                  v-else-if="row.zoom"
                  type="text"
                  size="tiny"
                  class="text-left"
                  data-zoom
                  :label="row.label"
                  @click="emit('zoomRow', row.key)"
                >
                  <span class="sr-only">Show the next 10</span>
                </Button>
                <Button
                  v-else-if="row.control"
                  type="text"
                  size="tiny"
                  class="text-left"
                  :label="row.label"
                  @click="
                    row.control === 'back'
                      ? emit('backRow', row.key)
                      : emit('zoomRow', row.key)
                  "
                />
                <span v-else>
                  {{ row.label }}
                  <span v-if="row.hint" class="block text-sm">{{
                    row.hint
                  }}</span>
                </span>
              </div>
              <div
                v-if="isOpen('row', row.key)"
                :id="menuId('row', row.key)"
                class="mt-1 flex flex-col items-start"
              >
                <Button
                  type="text"
                  size="tiny"
                  :label="row.selected ? 'Remove selection' : 'Select'"
                  @click="emit('selectRow', row.key)"
                />
              </div>
            </th>
            <td
              v-for="{ index } in visibleColumns"
              :key="index"
              class="p-2 border border-theme align-top whitespace-nowrap"
            >
              {{ row.control ? "" : row.cells[index] ?? EMPTY }}
            </td>
            <td
              v-if="totals"
              class="p-2 border border-theme align-top whitespace-nowrap"
            >
              {{ row.control ? "" : row.total ?? EMPTY }}
            </td>
          </tr>
          <tr v-if="totals">
            <th
              scope="row"
              class="p-2 border border-theme font-normal text-record-label"
            >
              Total
            </th>
            <td
              v-for="{ index } in visibleColumns"
              :key="index"
              class="p-2 border border-theme align-top whitespace-nowrap"
            >
              {{ totals.cells[index] ?? EMPTY }}
            </td>
            <td class="p-2 border border-theme align-top whitespace-nowrap">
              {{ totals.total ?? EMPTY }}
            </td>
          </tr>
        </tbody>
      </table>
    </div>
    <p
      v-if="hidden.left || hidden.right"
      class="mt-1 text-sm"
      aria-hidden="true"
    >
      Scroll sideways for more columns
    </p>
  </div>
</template>
