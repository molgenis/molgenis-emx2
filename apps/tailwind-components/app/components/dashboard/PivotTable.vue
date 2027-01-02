<script setup lang="ts">
import { useResizeObserver } from "@vueuse/core";
import { computed, nextTick, ref, useTemplateRef, watch } from "vue";
import {
  layoutRows,
  type IPivotColumn,
  type IPivotRow,
  type IPivotTotals,
} from "../../utils/dashboard/pivot";
import Button from "../Button.vue";
import DashboardHiddenMark from "./DashboardHiddenMark.vue";

interface IPivotTable {
  id: string;
  caption: string;
  levels: string[];
  columnLabel?: string | null;
  busy?: boolean;
  columns: IPivotColumn[];
  rows: IPivotRow[];
  totals?: IPivotTotals | null;
  overlaps?: boolean;
  hideSubtotals?: boolean;
  dropEdge?: "rows" | "columns" | null;
  dropReady?: boolean;
}

const OUTLINE = "outline outline-2 outline-current";
const READY = "outline outline-1 outline-dashed";
const outlineOf = (edge: "rows" | "columns") =>
  props.dropEdge === edge ? OUTLINE : props.dropReady ? READY : "";
const props = withDefaults(defineProps<IPivotTable>(), {
  totals: null,
  columnLabel: null,
});

const emit = defineEmits<{
  selectRow: [key: string];
  selectColumn: [key: string];
  toggleRow: [key: string];
  zoomRow: [key: string];
  backRow: [key: string];
  zoomColumn: [key: string];
  removeLevel: [index: number];
  removeColumn: [];
}>();

const root = useTemplateRef<HTMLElement>("root");
const EMPTY = "–";
// 7.6px padding around one 16.8px line keeps a one-line label 2rem high, as a tiny Button.
const LABEL_BOX = "min-h-8 py-[7.6px]";
const LABEL = `block px-2 text-heading-sm ${LABEL_BOX}`;
const LABEL_BUTTON = `!h-auto text-left ${LABEL_BOX}`;
const EMPTY_LABEL = "italic text-input-description";

const visibleColumns = computed(() =>
  props.columns.map((column, index) => ({ column, index }))
);

const lines = computed(() =>
  layoutRows(props.rows, props.levels.length, !!props.hideSubtotals)
);

const hasTotal = computed(() => props.totals?.total !== undefined);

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
</script>

<template>
  <div ref="root" class="text-record-value text-heading-sm">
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
              v-if="visibleColumns.length > 0"
              :colspan="visibleColumns.length"
              :aria-labelledby="
                columnLabel !== null ? `${id}-column-name` : undefined
              "
              data-drop-edge="columns"
              class="p-0 border border-theme font-normal align-top"
              :class="outlineOf('columns')"
            >
              <div v-if="columnLabel !== null" class="flex items-start gap-1">
                <span :id="`${id}-column-name`" :class="LABEL">{{
                  columnLabel
                }}</span>
                <Button
                  type="text"
                  size="tiny"
                  iconOnly
                  icon="cross"
                  :label="`Remove column ${columnLabel}`"
                  @click="emit('removeColumn')"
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
              :aria-labelledby="`${id}-level-${index}-name`"
              data-drop-edge="rows"
              class="p-0 border border-theme font-normal align-top"
              :class="outlineOf('rows')"
            >
              <div class="flex items-start gap-1">
                <span :id="`${id}-level-${index}-name`" :class="LABEL">{{
                  level
                }}</span>
                <Button
                  type="text"
                  size="tiny"
                  iconOnly
                  icon="cross"
                  :label="`Remove row level ${level}`"
                  @click="emit('removeLevel', index)"
                />
              </div>
            </th>
            <th
              v-for="{ column } in visibleColumns"
              :key="column.key"
              scope="col"
              data-drop-edge="columns"
              class="p-0 border border-theme font-normal align-top"
              :class="{
                'bg-hover': column.selected,
                [outlineOf('columns')]: true,
              }"
            >
              <Button
                v-if="column.selectable"
                type="text"
                size="tiny"
                :class="[
                  LABEL_BUTTON,
                  { 'font-bold': column.selected, [EMPTY_LABEL]: column.empty },
                ]"
                :label="column.label"
                :aria-pressed="column.selected"
                @click="emit('selectColumn', column.key)"
              />
              <Button
                v-else-if="column.zoom"
                type="text"
                size="tiny"
                :class="LABEL_BUTTON"
                data-zoom
                :label="column.label"
                @click="emit('zoomColumn', column.key)"
              >
                <span class="sr-only">Show the next 10</span>
              </Button>
              <span v-else :class="[LABEL, { [EMPTY_LABEL]: column.empty }]">{{
                column.label
              }}</span>
            </th>
            <th
              v-if="hasTotal"
              scope="col"
              class="p-0 border border-theme font-normal align-top"
            >
              <span :class="LABEL">Total</span>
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
                class="p-0 border border-theme align-top font-normal"
              >
                <span :class="LABEL">Total</span>
              </th>
              <th
                v-else
                scope="row"
                :rowspan="cell.rowSpan"
                :colspan="cell.colSpan"
                data-drop-edge="rows"
                class="p-0 border border-theme align-top font-normal"
                :class="{
                  'bg-hover': cell.row.selected,
                  [outlineOf('rows')]: true,
                }"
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
                    type="text"
                    size="tiny"
                    :label="cell.row.label"
                    :class="[
                      LABEL_BUTTON,
                      {
                        'font-bold': cell.row.selected,
                        [EMPTY_LABEL]: cell.row.empty,
                      },
                    ]"
                    :aria-pressed="cell.row.selected"
                    @click="emit('selectRow', cell.row.key)"
                  />
                  <Button
                    v-else-if="cell.row.zoom"
                    type="text"
                    size="tiny"
                    :class="LABEL_BUTTON"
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
                    :class="LABEL_BUTTON"
                    :label="cell.row.label"
                    @click="
                      cell.row.control === 'back'
                        ? emit('backRow', cell.row.key)
                        : emit('zoomRow', cell.row.key)
                    "
                  />
                  <span
                    v-else
                    :class="[LABEL, { [EMPTY_LABEL]: cell.row.empty }]"
                    >{{ cell.row.label }}</span
                  >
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
              {{ line.data.control ? "" : line.data.total ?? EMPTY
              }}<DashboardHiddenMark v-if="line.data.hiddenNone" />
            </td>
          </tr>
          <tr v-if="totals">
            <th
              scope="row"
              :colspan="levels.length"
              class="p-0 border border-theme font-normal align-top"
            >
              <span :class="LABEL"
                >Total
                <span v-if="overlaps" class="text-input-description"
                  >(groups overlap)</span
                ></span
              >
            </th>
            <td
              v-for="{ index } in visibleColumns"
              :key="index"
              class="p-2 border border-theme align-top whitespace-nowrap"
            >
              {{ totals.cells[index] ?? EMPTY
              }}<DashboardHiddenMark v-if="totals.cellsHidden?.[index]" />
            </td>
            <td
              v-if="hasTotal"
              class="p-2 border border-theme align-top whitespace-nowrap"
            >
              {{ totals.total ?? EMPTY
              }}<DashboardHiddenMark v-if="totals.totalHidden" />
            </td>
          </tr>
        </tbody>
      </table>
    </div>
    <p
      v-if="hidden.left || hidden.right"
      class="mt-1 text-body-sm"
      aria-hidden="true"
    >
      Scroll sideways for more columns
    </p>
  </div>
</template>
