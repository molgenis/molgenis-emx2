<script setup lang="ts">
import { useResizeObserver } from "@vueuse/core";
import { computed, nextTick, ref, watch } from "vue";
import type { IDimensionPath } from "../../utils/cube/dimensionNodes";
import {
  layoutRows,
  type IPivotColumn,
  type IPivotRow,
  type IPivotTotals,
} from "../../utils/cube/pivot";
import Button from "../Button.vue";
import InputCheckbox from "../input/Checkbox.vue";
import CubePathPicker from "./CubePathPicker.vue";

interface IPivotTable {
  id: string;
  caption: string;
  levels: string[];
  columnLabel?: string | null;
  paths?: IDimensionPath[];
  columns: IPivotColumn[];
  rows: IPivotRow[];
  totals?: IPivotTotals | null;
}

const props = withDefaults(defineProps<IPivotTable>(), {
  totals: null,
  columnLabel: null,
  paths: () => [],
});

const emit = defineEmits<{
  selectRow: [key: string];
  selectColumn: [key: string];
  toggleRow: [key: string];
  zoomRow: [key: string];
  backRow: [key: string];
  zoomColumn: [key: string];
  changeLevel: [index: number, path: string[]];
  addLevel: [path: string[]];
  removeLevel: [index: number];
  changeColumn: [path: string[]];
  addColumn: [path: string[]];
  removeColumn: [];
}>();

const picking = ref<string | null>(null);
let pickedFrom = "";

function startPicking(key: string) {
  picking.value = key;
  pickedFrom = key;
}

function picked(path: string[]) {
  const key = picking.value ?? "";
  closedPicker();
  if (key.startsWith("level-")) {
    emit("changeLevel", Number(key.slice(6)), path);
  } else if (key === "add-level") {
    emit("addLevel", path);
  } else if (key === "column") {
    emit("changeColumn", path);
  } else {
    emit("addColumn", path);
  }
}

async function closedPicker() {
  picking.value = null;
  await nextTick();
  document.querySelector<HTMLElement>(`[data-header="${pickedFrom}"]`)?.focus();
}

const EMPTY = "–";

const hideEmpty = ref<string | boolean>(false);
const menu = ref<string | null>(null);

const visibleColumns = computed(() =>
  props.columns.flatMap((column, index) =>
    hideEmpty.value &&
    props.rows.every((row) => row.control || row.cells[index] === null)
      ? []
      : [{ column, index }]
  )
);

const lines = computed(() =>
  layoutRows(props.rows, props.levels.length, !!hideEmpty.value)
);

const hasTotal = computed(() => props.totals?.total !== undefined);

const menuId = (kind: "row" | "column", key: string) =>
  `${props.id}-${kind}-${key}`.replace(/[^\w-]/g, "_");

const isOpen = (kind: "row" | "column", key: string) =>
  menu.value === menuId(kind, key);

const controls = (kind: "row" | "column", key: string) =>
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
watch([lines, visibleColumns], () => nextTick(measure));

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
      <InputCheckbox v-model="hideEmpty" />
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
            <td :colspan="levels.length" class="border border-theme"></td>
            <th
              :colspan="visibleColumns.length"
              scope="colgroup"
              class="p-2 border border-theme text-record-label align-top"
            >
              <div class="flex flex-wrap items-center">
                <template v-if="columnLabel !== null">
                  {{ columnLabel }}
                  <CubePathPicker
                    v-if="picking === 'column'"
                    :id="`${id}-pick`"
                    :label="`Change ${columnLabel}`"
                    :paths="paths"
                    @pick="picked"
                    @close="closedPicker"
                  />
                  <Button
                    v-else
                    type="text"
                    size="tiny"
                    icon="edit"
                    iconOnly
                    data-header="column"
                    :label="`Change ${columnLabel}`"
                    @click="startPicking('column')"
                  />
                  <Button
                    type="text"
                    size="tiny"
                    icon="cross"
                    iconOnly
                    :label="`Remove ${columnLabel}`"
                    @click="emit('removeColumn')"
                  />
                </template>
                <CubePathPicker
                  v-else-if="picking === 'add-column'"
                  :id="`${id}-pick`"
                  label="Add column"
                  :paths="paths"
                  @pick="picked"
                  @close="closedPicker"
                />
                <Button
                  v-else
                  type="text"
                  size="tiny"
                  icon="plus"
                  data-header="add-column"
                  label="Add column"
                  @click="startPicking('add-column')"
                />
              </div>
            </th>
            <td v-if="hasTotal" class="border border-theme"></td>
          </tr>
          <tr>
            <th
              v-for="(level, index) in levels"
              :key="level"
              scope="col"
              class="p-2 border border-theme text-record-label align-top"
            >
              <div class="flex flex-wrap items-center">
                {{ level }}
                <CubePathPicker
                  v-if="picking === `level-${index}`"
                  :id="`${id}-pick`"
                  :label="`Change ${level}`"
                  :paths="paths"
                  @pick="picked"
                  @close="closedPicker"
                />
                <Button
                  v-else
                  type="text"
                  size="tiny"
                  icon="edit"
                  iconOnly
                  :data-header="`level-${index}`"
                  :label="`Change ${level}`"
                  @click="startPicking(`level-${index}`)"
                />
                <Button
                  v-if="levels.length > 1"
                  type="text"
                  size="tiny"
                  icon="cross"
                  iconOnly
                  :label="`Remove ${level}`"
                  @click="emit('removeLevel', index)"
                />
                <template v-if="index === levels.length - 1">
                  <CubePathPicker
                    v-if="picking === 'add-level'"
                    :id="`${id}-pick`"
                    label="Add row level"
                    :paths="paths"
                    @pick="picked"
                    @close="closedPicker"
                  />
                  <Button
                    v-else
                    type="text"
                    size="tiny"
                    icon="plus"
                    iconOnly
                    data-header="add-level"
                    label="Add row level"
                    @click="startPicking('add-level')"
                  />
                </template>
              </div>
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
                <Button
                  :id="`${menuId('column', column.key)}-trigger`"
                  type="text"
                  size="tiny"
                  class="text-left"
                  :class="{ 'font-bold': column.selected }"
                  :label="column.label"
                  aria-haspopup="true"
                  :aria-expanded="isOpen('column', column.key)"
                  :aria-controls="controls('column', column.key)"
                  @click="toggleMenu(menuId('column', column.key))"
                >
                  <span v-if="column.selected" class="sr-only">(selected)</span>
                </Button>
                <div
                  v-if="isOpen('column', column.key)"
                  :id="menuId('column', column.key)"
                  class="mt-1 flex flex-col items-start"
                >
                  <Button
                    type="text"
                    size="tiny"
                    :label="column.selected ? 'Remove selection' : 'Select'"
                    @click="emit('selectColumn', column.key)"
                  />
                </div>
              </template>
              <Button
                v-else-if="column.zoom"
                type="text"
                size="tiny"
                class="text-left"
                data-zoom
                :label="column.label"
                @click="emit('zoomColumn', column.key)"
              >
                <span class="sr-only">Show the next 10</span>
              </Button>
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
              v-if="hasTotal"
              scope="col"
              class="p-2 border border-theme text-record-label"
            >
              Total
            </th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="line in lines" :key="line.key">
            <template
              v-for="cell in line.lead"
              :key="`${cell.row.key}:${cell.kind}`"
            >
              <th
                v-if="cell.kind === 'total'"
                scope="row"
                :colspan="cell.colSpan"
                class="p-2 border border-theme align-top font-normal text-record-label"
              >
                Total
              </th>
              <th
                v-else
                scope="row"
                :rowspan="cell.rowSpan"
                :colspan="cell.colSpan"
                class="p-2 border border-theme align-top font-normal"
                :class="{ 'bg-hover': cell.row.selected }"
                @keydown.esc="closeMenu(menuId('row', cell.row.key))"
              >
                <div class="flex items-start gap-1">
                  <Button
                    v-if="cell.row.open !== null"
                    type="text"
                    size="tiny"
                    iconOnly
                    :icon="cell.row.open ? 'caret-down' : 'caret-right'"
                    :label="`${cell.row.open ? 'Collapse' : 'Expand'} ${
                      cell.row.label
                    }`"
                    :aria-expanded="cell.row.open"
                    @click="emit('toggleRow', cell.row.key)"
                  />
                  <Button
                    v-if="cell.row.selectable"
                    :id="`${menuId('row', cell.row.key)}-trigger`"
                    type="text"
                    size="tiny"
                    class="text-left"
                    :label="cell.row.label"
                    :class="{ 'font-bold': cell.row.selected }"
                    aria-haspopup="true"
                    :aria-expanded="isOpen('row', cell.row.key)"
                    :aria-controls="controls('row', cell.row.key)"
                    @click="toggleMenu(menuId('row', cell.row.key))"
                  >
                    <span v-if="cell.row.selected" class="sr-only"
                      >(selected)</span
                    >
                  </Button>
                  <Button
                    v-else-if="cell.row.zoom"
                    type="text"
                    size="tiny"
                    class="text-left"
                    data-zoom
                    :label="cell.row.label"
                    @click="emit('zoomRow', cell.row.key)"
                  >
                    <span class="sr-only">Show the next 10</span>
                  </Button>
                  <Button
                    v-else-if="cell.row.control"
                    type="text"
                    size="tiny"
                    class="text-left"
                    :label="cell.row.label"
                    @click="
                      cell.row.control === 'back'
                        ? emit('backRow', cell.row.key)
                        : emit('zoomRow', cell.row.key)
                    "
                  />
                  <span v-else>
                    {{ cell.row.label }}
                    <span v-if="cell.row.hint" class="block text-sm">{{
                      cell.row.hint
                    }}</span>
                  </span>
                </div>
                <div
                  v-if="isOpen('row', cell.row.key)"
                  :id="menuId('row', cell.row.key)"
                  class="mt-1 flex flex-col items-start"
                >
                  <Button
                    type="text"
                    size="tiny"
                    :label="cell.row.selected ? 'Remove selection' : 'Select'"
                    @click="emit('selectRow', cell.row.key)"
                  />
                </div>
              </th>
            </template>
            <td
              v-for="{ index } in visibleColumns"
              :key="index"
              class="p-2 border border-theme align-top whitespace-nowrap"
            >
              {{ line.data.control ? "" : line.data.cells[index] ?? EMPTY }}
            </td>
            <td
              v-if="hasTotal"
              class="p-2 border border-theme align-top whitespace-nowrap"
            >
              {{ line.data.control ? "" : line.data.total ?? EMPTY }}
            </td>
          </tr>
          <tr v-if="totals">
            <th
              scope="row"
              :colspan="levels.length"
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
            <td
              v-if="hasTotal"
              class="p-2 border border-theme align-top whitespace-nowrap"
            >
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
