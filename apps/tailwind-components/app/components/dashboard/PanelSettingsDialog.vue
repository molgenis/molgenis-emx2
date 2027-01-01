<script setup lang="ts">
import { computed, ref, watch } from "vue";
import type { IColumn } from "../../../../metadata-utils/src/types";
import type {
  DashboardOrder,
  GridSpec,
  IDashboardDimension,
  IDashboardPanel,
} from "../../../types/dashboard";
import type {
  GroupByQuery,
  IGroupByLogEntry,
} from "../../composables/useDashboardLoad";
import { countTable, countTargets } from "../../utils/dashboard/count";
import type {
  IDimensionPath,
  IFieldNode,
} from "../../utils/dashboard/dimensionNodes";
import type {
  GroupByFilter,
  ResolveDimension,
} from "../../utils/dashboard/filter";
import { defaultLayout } from "../../utils/dashboard/layout";
import { layoutSize } from "../../utils/dashboard/resize";
import {
  newPanel,
  newPivot,
  ORDER_LABELS,
  orderChoices,
  panelDimensions,
  validOrder,
} from "../../utils/dashboard/panel";
import Button from "../Button.vue";
import InputRadioGroup from "../input/RadioGroup.vue";
import InputCheckbox from "../input/Checkbox.vue";
import InputSelect from "../input/Select.vue";
import Message from "../Message.vue";
import Modal from "../Modal.vue";
import TextNoResultsMessage from "../text/NoResultsMessage.vue";
import DashboardCountPanel from "./DashboardCountPanel.vue";
import DashboardQueryLog from "./DashboardQueryLog.vue";
import DashboardChartPanel from "./DashboardChartPanel.vue";
import DashboardPivotPanel from "./DashboardPivotPanel.vue";
import DashboardFieldsTree from "./DashboardFieldsTree.vue";

type Kind = IDashboardPanel["kind"];
type Layout = IDashboardPanel["layout"];

const DEFAULT_GRID: GridSpec = {
  columns: 3,
  columnWidth: 360,
  gap: 16,
  rowHeight: 176,
};

interface IPanelSettingsDialog {
  root: string;
  paths: IDimensionPath[] | null;
  loadFields: (trail: IColumn[]) => Promise<IFieldNode[]>;
  rootLabel?: string;
  error?: string;
  query: GroupByQuery;
  cohort: (draft: IDashboardPanel) => GroupByFilter | undefined;
  panel?: IDashboardPanel;
  panelId: string;
  total: number;
  position?: number;
  grid?: GridSpec;
}

const props = defineProps<IPanelSettingsDialog>();

const visible = defineModel<boolean>("visible", { default: false });

const emit = defineEmits<{
  retry: [];
  apply: [panel: IDashboardPanel, position: number];
  remove: [];
}>();

const KIND_LABELS: Record<Kind, string> = {
  chart: "Chart",
  pivot: "Pivot table",
  count: "Count tile",
};
const VIEW_KEYS = ["chart", "table"] as const;
const VIEW_LABELS = { chart: "Chart", table: "Table" } as const;
const HEIGHT_KEYS = [1, 2, 3, 4] as const;
const HEIGHT_LABELS: Record<Layout["height"], string> = {
  1: "1 row",
  2: "2 rows",
  3: "3 rows",
  4: "4 rows",
};
const WIDTH_KEYS = [1, 2, 3] as const;
const WIDTH_LABELS: Record<Layout["width"], string> = {
  1: "1 column",
  2: "2 columns",
  3: "3 columns",
};

const isKind = (value: unknown): value is Kind =>
  typeof value === "string" && Object.hasOwn(KIND_LABELS, value);

interface ISetting {
  id: string;
  label: string;
  options: string[];
  value: string | undefined;
  set: (label: string) => void;
}

function choice<K extends string | number>(
  id: string,
  label: string,
  keys: readonly K[],
  labels: Record<K, string>,
  value: K,
  set: (key: K) => void
): ISetting {
  return {
    id,
    label,
    options: keys.map((key) => labels[key]),
    value: labels[value],
    set: (picked) => {
      const key = keys.find((entry) => labels[entry] === picked);
      if (key !== undefined) set(key);
    },
  };
}

const kinds = Object.entries(KIND_LABELS).map(([value, label]) => ({
  value,
  label,
}));

const chosenKind = ref<string | undefined>();
const picks = ref<IDimensionPath[] | null>([]);
const rowSlots = ref<(IDimensionPath | null)[] | null>([null]);
const columnPick = ref<IDimensionPath | null | undefined>(null);
const hideEmptyPick = ref<boolean | undefined>();
const pickedPaths = ref<IDimensionPath[]>([]);
const activeSlot = ref<number | "column">(0);
const height = ref<Layout["height"]>(4);
const width = ref<Layout["width"]>(1);
const positionPick = ref(0);
const orderPick = ref<DashboardOrder | undefined>();
const viewPick = ref<"chart" | "table" | undefined>();

const kind = computed<Kind | undefined>(
  () =>
    props.panel?.kind ??
    (isKind(chosenKind.value) ? chosenKind.value : undefined)
);

const knownPaths = computed(() =>
  props.paths ? [...props.paths, ...pickedPaths.value] : null
);

const lookup = (dimension: IDashboardDimension) =>
  knownPaths.value?.find((entry) => entry.value === dimension.path.join("/"));

const resolve: ResolveDimension = (dimension) => {
  const found = lookup(dimension);
  if (!found)
    throw new Error(`Dimension ${dimension.path.join(" › ")} is not loaded`);
  return found.columns;
};

const targets = computed(() =>
  countTargets(props.paths ?? [], props.rootLabel ?? "Root table")
);

const originalPicks = computed<IDimensionPath[] | null>(() => {
  const own = props.panel;
  if (!own || own.kind === "pivot") return null;
  const wanted = (own.kind === "count" ? own.path : own.dimension.path).join(
    "/"
  );
  const list = own.kind === "count" ? targets.value : props.paths ?? [];
  const found = list.find((entry) => entry.path.join("/") === wanted);
  return found ? [found] : null;
});

const originalPivot = computed(() => {
  const own = props.panel;
  if (own?.kind !== "pivot") return null;
  const rows = own.rows.map(lookup);
  const column = own.columns ? lookup(own.columns) : null;
  if (rows.some((row) => !row) || (own.columns && !column)) return null;
  return {
    rows: rows.filter((row) => row !== undefined),
    column: column ?? null,
  };
});

const pivotUntouched = computed(
  () => rowSlots.value === null && columnPick.value === undefined
);

const locked = computed(() => {
  const own = props.panel;
  if (!own) return false;
  return own.kind === "pivot"
    ? pivotUntouched.value && originalPivot.value === null
    : picks.value === null && originalPicks.value === null;
});

const effectivePicks = computed(() => picks.value ?? originalPicks.value ?? []);

const slots = computed<(IDimensionPath | null)[]>(
  () => rowSlots.value ?? originalPivot.value?.rows ?? [null]
);
const column = computed(() =>
  columnPick.value === undefined
    ? originalPivot.value?.column ?? null
    : columnPick.value
);
const rowPicks = computed(() => slots.value.filter((row) => row !== null));
const MAX_LEVELS = 3;

function reset() {
  const own = props.panel;
  chosenKind.value = undefined;
  picks.value = own ? null : [];
  rowSlots.value = own ? null : [null];
  columnPick.value = own ? undefined : null;
  hideEmptyPick.value = undefined;
  pickedPaths.value = [];
  activeSlot.value = 0;
  orderPick.value = undefined;
  viewPick.value = undefined;
  const layout = own?.layout ?? defaultLayout("chart");
  height.value = layout.height;
  width.value = layout.width;
  positionPick.value = own ? props.position ?? 0 : props.total;
}

watch(visible, (open) => open && reset(), { immediate: true });

watch(chosenKind, (next) => {
  if (props.panel) return;
  picks.value = [];
  rowSlots.value = [null];
  columnPick.value = null;
  if (isKind(next)) {
    const layout = defaultLayout(next);
    height.value = layout.height;
    width.value = layout.width;
  }
});

watch([picks, rowSlots, columnPick], () => {
  orderPick.value = undefined;
  viewPick.value = undefined;
});

const base = computed<IDashboardPanel | null>(() => {
  const own = props.panel;
  if (locked.value) return own ?? null;
  const layout = { height: height.value, width: width.value };
  if (kind.value === "pivot") {
    if (own && pivotUntouched.value) return own;
    const rows = rowPicks.value.map(({ path }) => ({ path }));
    const columns = column.value ? { path: column.value.path } : undefined;
    return rows.length
      ? newPivot(props.panelId, rows, columns, layout, resolve)
      : null;
  }
  if (own && picks.value === null) return own;
  const chosen = kind.value;
  if (!chosen || effectivePicks.value.length === 0) return null;
  return newPanel(
    props.panelId,
    chosen,
    effectivePicks.value.map(({ path }) => ({ path })),
    layout,
    resolve
  );
});

const ready = computed(() => {
  const own = base.value;
  if (!own) return false;
  return own.kind === "count"
    ? countTable(knownPaths.value, own.path, props.root) !== null
    : panelDimensions(own).every((dimension) => lookup(dimension));
});

const orders = computed(() =>
  base.value && ready.value ? orderChoices(base.value, resolve) : []
);

const draft = computed<IDashboardPanel | null>(() => {
  const own = base.value;
  if (!own) return null;
  const layout = { height: height.value, width: width.value };
  if (own.kind === "count" || !ready.value) return { ...own, layout };
  const wanted = { ...own, layout, order: orderPick.value ?? own.order };
  if (own.kind === "chart") {
    return validOrder({ ...wanted, view: viewPick.value ?? own.view }, resolve);
  }
  const { hideEmpty: kept, ...rest } = { ...own, layout, order: wanted.order };
  const hide = hideEmptyPick.value ?? kept ?? false;
  return validOrder({ ...rest, ...(hide ? { hideEmpty: true } : {}) }, resolve);
});

const hideEmptyOn = computed(
  () =>
    hideEmptyPick.value ??
    (props.panel?.kind === "pivot" ? props.panel.hideEmpty ?? false : false)
);

const positionLabels = computed(() => {
  const count = props.panel ? props.total : props.total + 1;
  return Array.from({ length: count }, (_, i) => `${i + 1} of ${count}`);
});

const countLabel = (path: string[]) =>
  path.length
    ? targets.value.find((entry) => entry.path.join("/") === path.join("/"))
        ?.label ?? path.join(" › ")
    : props.rootLabel ?? props.root;

const lockedLabels = computed(() => {
  const own = props.panel;
  if (!own) return [];
  if (own.kind === "count") return [countLabel(own.path)];
  return panelDimensions(own).map(
    (dimension) => lookup(dimension)?.label ?? dimension.path.join(" › ")
  );
});

const settings = computed<ISetting[]>(() => {
  const own = draft.value;
  if (!own) return [];
  const list: ISetting[] = [];
  if (own.kind !== "count" && orders.value.length) {
    list.push(
      choice(
        "order",
        "Order",
        orders.value,
        ORDER_LABELS,
        own.order,
        (next) => {
          orderPick.value = next;
        }
      )
    );
  }
  if (own.kind === "chart" && ready.value) {
    list.push(
      choice("view", "View", VIEW_KEYS, VIEW_LABELS, own.view, (next) => {
        viewPick.value = next;
      })
    );
  }
  list.push(
    choice(
      "height",
      "Height",
      HEIGHT_KEYS,
      HEIGHT_LABELS,
      height.value,
      (next) => {
        height.value = next;
      }
    ),
    choice("width", "Width", WIDTH_KEYS, WIDTH_LABELS, width.value, (next) => {
      width.value = next;
    }),
    {
      id: "position",
      label: "Position",
      options: positionLabels.value,
      value: positionLabels.value[positionPick.value],
      set: (label) => {
        const at = positionLabels.value.indexOf(label);
        if (at >= 0) positionPick.value = at;
      },
    }
  );
  return list;
});

const queryLog = ref<IGroupByLogEntry[]>([]);

const previewPanel = computed<IDashboardPanel | null>(() =>
  draft.value ? { ...draft.value, id: `${draft.value.id}-preview` } : null
);

const previewFilter = computed(() =>
  draft.value ? props.cohort(draft.value) : undefined
);

const previewSize = computed(() => {
  const layout = draft.value?.layout;
  if (!layout) return undefined;
  const { width, height } = layoutSize(layout, props.grid ?? DEFAULT_GRID);
  return { width: `${width}px`, height: `${height}px` };
});

const previewTitle = computed(() =>
  props.panel ? "Panel settings" : "Add panel"
);

function setRow(index: number, option: IDimensionPath | null | undefined) {
  if (!option) return;
  rowSlots.value = slots.value.map((row, i) => (i === index ? option : row));
}

function addRow() {
  rowSlots.value = [...slots.value, null];
  activeSlot.value = slots.value.length - 1;
}

function removeRow(index: number) {
  rowSlots.value = slots.value.filter((_, i) => i !== index);
  activeSlot.value = 0;
}

function remember(option: IDimensionPath): IDimensionPath {
  if (!knownPaths.value?.some((entry) => entry.value === option.value)) {
    pickedPaths.value = [...pickedPaths.value, option];
  }
  return option;
}

function choose(node: IFieldNode) {
  picks.value = [remember(node.dimension)];
}

function pickForPivot(node: IFieldNode) {
  const option = remember(node.dimension);
  if (activeSlot.value === "column") columnPick.value = option;
  else setRow(activeSlot.value, option);
}

const activePivotPick = computed(() =>
  activeSlot.value === "column"
    ? column.value
    : slots.value[activeSlot.value] ?? null
);

const takenByOthers = computed(() =>
  [
    ...slots.value.map((row, index) =>
      activeSlot.value === index ? null : row
    ),
    activeSlot.value === "column" ? null : column.value,
  ]
    .filter((entry) => entry !== null)
    .map((entry) => entry.value)
);

function apply() {
  if (!draft.value) return;
  emit("apply", draft.value, positionPick.value);
  visible.value = false;
}

function remove() {
  emit("remove");
  visible.value = false;
}
</script>

<template>
  <Modal
    v-model:visible="visible"
    :title="previewTitle"
    size="large"
    width="w-[95vw]"
    maxWidth="max-w-none"
  >
    <div
      class="p-8 flex flex-col lg:flex-row gap-8 text-record-value lg:h-full min-h-0"
    >
      <div
        class="flex min-h-0 flex-col gap-6 lg:w-2/5 lg:min-w-95 lg:max-w-lg lg:shrink-0"
      >
        <fieldset v-if="!panel">
          <legend class="font-bold mb-2">Panel type</legend>
          <InputRadioGroup
            id="dashboard-panel-kind"
            :options="kinds"
            v-model="chosenKind"
          />
        </fieldset>

        <section
          v-if="kind"
          class="flex min-h-0 flex-1 flex-col"
          :aria-label="kind === 'count' ? 'Table' : 'Dimensions'"
        >
          <h3 class="block font-bold mb-2">
            {{
              kind === "chart"
                ? "Dimension"
                : kind === "count"
                ? "Table"
                : "Dimensions"
            }}
          </h3>
          <ul v-if="locked" class="list-none m-0 p-0">
            <li v-for="label in lockedLabels" :key="label" class="font-bold">
              {{ label }}
            </li>
          </ul>
          <template v-else-if="kind !== 'pivot'">
            <div v-if="error" role="alert">
              <Message id="dashboard-panel-root-error" invalid>{{
                error
              }}</Message>
              <Button
                type="text"
                size="small"
                label="Try again"
                @click="emit('retry')"
              />
            </div>
            <TextNoResultsMessage
              v-else-if="paths && paths.length === 0 && kind !== 'count'"
              label="No dimensions to pick here. You may not be allowed to see counts for this table."
            />
            <DashboardFieldsTree
              v-else-if="paths"
              id="dashboard-panel-dimension"
              mode="pick"
              :pickKind="kind === 'count' ? 'table' : 'column'"
              :rootLabel="rootLabel ?? root"
              :load="loadFields"
              :selected="effectivePicks[0]?.value ?? null"
              @pick="choose"
            />
            <p v-else role="status">Loading</p>
          </template>
          <template v-else>
            <div v-if="error" role="alert">
              <Message id="dashboard-panel-root-error" invalid>{{
                error
              }}</Message>
              <Button
                type="text"
                size="small"
                label="Try again"
                @click="emit('retry')"
              />
            </div>
            <TextNoResultsMessage
              v-else-if="paths && paths.length === 0"
              label="No dimensions to pick here. You may not be allowed to see counts for this table."
            />
            <p v-else-if="!paths" role="status">Loading</p>
            <div v-else class="flex min-h-0 flex-1 flex-col gap-4">
              <div class="flex flex-col gap-2">
                <div
                  v-for="(row, index) in slots"
                  :key="index"
                  class="flex items-center gap-2"
                >
                  <button
                    :id="`dashboard-panel-row-${index}`"
                    type="button"
                    :aria-pressed="activeSlot === index"
                    class="flex min-w-0 flex-1 gap-2 border border-theme rounded-alt px-3 py-2 text-left text-heading-sm hover:bg-hover"
                    :class="{ 'bg-hover': activeSlot === index }"
                    @click="activeSlot = index"
                  >
                    <span class="shrink-0">Row level {{ index + 1 }}</span>
                    <span class="truncate font-bold">{{
                      row?.label ?? "Pick a row dimension"
                    }}</span>
                  </button>
                  <Button
                    v-if="slots.length > 1"
                    type="text"
                    size="small"
                    icon="cross"
                    iconOnly
                    :label="`Remove row level ${index + 1}`"
                    @click="removeRow(index)"
                  />
                </div>
                <div v-if="slots.length < MAX_LEVELS">
                  <Button
                    type="text"
                    size="small"
                    icon="plus"
                    label="Add row level"
                    :disabled="slots.some((row) => row === null)"
                    @click="addRow"
                  />
                </div>
                <div class="flex items-center gap-2">
                  <button
                    id="dashboard-panel-column"
                    type="button"
                    :aria-pressed="activeSlot === 'column'"
                    class="flex min-w-0 flex-1 gap-2 border border-theme rounded-alt px-3 py-2 text-left text-heading-sm hover:bg-hover"
                    :class="{ 'bg-hover': activeSlot === 'column' }"
                    @click="activeSlot = 'column'"
                  >
                    <span class="shrink-0">Column dimension</span>
                    <span class="truncate font-bold">{{
                      column?.label ?? "No column dimension"
                    }}</span>
                  </button>
                  <Button
                    v-if="column"
                    type="text"
                    size="small"
                    label="Clear column"
                    @click="columnPick = null"
                  />
                </div>
                <label
                  for="dashboard-panel-hide-empty"
                  class="flex items-center gap-2"
                >
                  <InputCheckbox
                    id="dashboard-panel-hide-empty"
                    :modelValue="hideEmptyOn"
                    @update:modelValue="hideEmptyPick = !!$event"
                  />
                  Hide empty rows and columns
                </label>
              </div>
              <DashboardFieldsTree
                id="dashboard-panel-pivot-tree"
                mode="pick"
                :rootLabel="rootLabel ?? root"
                :load="loadFields"
                :selected="activePivotPick?.value ?? null"
                :taken="takenByOthers"
                @pick="pickForPivot"
              />
            </div>
          </template>
        </section>

        <div v-if="draft" class="flex flex-col gap-4">
          <div v-for="setting in settings" :key="setting.id">
            <label
              :for="`dashboard-panel-${setting.id}`"
              class="block font-bold mb-1"
              >{{ setting.label }}</label
            >
            <InputSelect
              :id="`dashboard-panel-${setting.id}`"
              :options="setting.options"
              :modelValue="setting.value"
              @update:modelValue="setting.set(String($event))"
            />
          </div>
        </div>
      </div>

      <div v-if="previewPanel && ready" class="min-w-0 flex-1 overflow-auto">
        <section aria-label="Preview">
          <div data-preview-box inert class="shrink-0" :style="previewSize">
            <DashboardChartPanel
              v-if="previewPanel.kind === 'chart'"
              :root="root"
              :rootLabel="rootLabel"
              :panel="previewPanel"
              :filter="previewFilter"
              :query="query"
              :columns="resolve(previewPanel.dimension)"
              @log="queryLog = $event"
            />
            <DashboardCountPanel
              v-else-if="previewPanel.kind === 'count'"
              :root="root"
              :panel="previewPanel"
              :filter="previewFilter"
              :query="query"
              :label="countLabel(previewPanel.path)"
              href=""
              @log="queryLog = $event"
            />
            <DashboardPivotPanel
              v-else
              :root="root"
              :rootLabel="rootLabel"
              :panel="previewPanel"
              :filter="previewFilter"
              :query="query"
              :resolve="resolve"
              @log="queryLog = $event"
            />
          </div>
        </section>
        <section aria-label="Query" class="mt-2">
          <DashboardQueryLog
            id="dashboard-panel-preview-query"
            :log="queryLog"
          />
        </section>
      </div>
    </div>

    <template #footer>
      <div class="py-4 flex flex-wrap items-center gap-x-4 gap-y-2">
        <Button v-if="panel" type="text" label="Remove panel" @click="remove" />
        <div class="ml-auto flex gap-4">
          <Button type="secondary" label="Cancel" @click="visible = false" />
          <Button
            :label="panel ? 'Apply' : 'Add panel'"
            :disabled="draft === null"
            @click="apply"
          />
        </div>
      </div>
    </template>
  </Modal>
</template>
