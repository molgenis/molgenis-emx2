<script setup lang="ts">
import { computed, nextTick, ref, useTemplateRef, watch } from "vue";
import type {
  CubeOrder,
  ICubeDimension,
  ICubePanel,
} from "../../../types/cube";
import type { CubeQuery, ICubeLogEntry } from "../../composables/useCubeLoad";
import { countTable, countTargets } from "../../utils/cube/count";
import {
  matchingPaths,
  type IDimensionPath,
} from "../../utils/cube/dimensionNodes";
import type { CubeFilter, ResolveDimension } from "../../utils/cube/filter";
import { defaultLayout } from "../../utils/cube/layout";
import {
  newPanel,
  ORDER_LABELS,
  orderChoices,
  panelDimensions,
} from "../../utils/cube/panel";
import Button from "../Button.vue";
import InputRadioGroup from "../input/RadioGroup.vue";
import InputListbox from "../input/Listbox.vue";
import Message from "../Message.vue";
import Modal from "../Modal.vue";
import TextNoResultsMessage from "../text/NoResultsMessage.vue";
import CubeCountPanel from "./CubeCountPanel.vue";
import CubeQueryLog from "./CubeQueryLog.vue";
import CubePanel from "./CubePanel.vue";
import CubePivotPanel from "./CubePivotPanel.vue";

type Kind = ICubePanel["kind"];
type Layout = ICubePanel["layout"];

export interface IGridSpec {
  columns: number;
  columnWidth: number;
  gap: number;
  rowHeight: number;
}

interface IPanelSettingsDialog {
  root: string;
  paths: IDimensionPath[] | null;
  rootLabel?: string;
  error?: string;
  query: CubeQuery;
  tableLink: (tableId: string, schemaId?: string) => string;
  cohort: (draft: ICubePanel) => CubeFilter | undefined;
  panel?: ICubePanel;
  panelId: string;
  total: number;
  position?: number;
  grid?: IGridSpec;
}

const props = defineProps<IPanelSettingsDialog>();

const visible = defineModel<boolean>("visible", { default: false });

const emit = defineEmits<{
  retry: [];
  apply: [panel: ICubePanel, position: number];
  remove: [];
}>();

const KIND_LABELS: Record<Kind, string> = {
  chart: "Chart",
  pivot: "Pivot table",
  count: "Count tile",
};
const VIEW_LABELS = { chart: "Chart", table: "Table" } as const;
const HEIGHT_LABELS: Record<Layout["height"], string> = {
  full: "Full",
  half: "Half",
};
const WIDTH_LABELS: Record<Layout["width"], string> = {
  1: "1 column",
  2: "2 columns",
  3: "3 columns",
};
const PREVIEW_WIDTH: Record<Layout["width"], string> = {
  1: "lg:w-1/3",
  2: "lg:w-2/3",
  3: "lg:w-full",
};
const PREVIEW_HEIGHT: Record<Layout["height"], string> = {
  full: "h-[45rem]",
  half: "h-[22rem]",
};

const isKind = (value: unknown): value is Kind =>
  typeof value === "string" && Object.hasOwn(KIND_LABELS, value);

const keyOf = <K extends string | number>(
  labels: Record<K, string>,
  label: unknown
): K | undefined =>
  (Object.keys(labels) as unknown as K[]).find((key) => labels[key] === label);

const kinds = Object.entries(KIND_LABELS).map(([value, label]) => ({
  value,
  label,
}));

const chosenKind = ref<string | undefined>();
const picks = ref<IDimensionPath[] | null>([]);
const searchTerm = ref("");
const height = ref<Layout["height"]>("full");
const width = ref<Layout["width"]>(1);
const positionPick = ref(0);
const orderPick = ref<CubeOrder | undefined>();
const viewPick = ref<"chart" | "table" | undefined>();
const applyButton = useTemplateRef<{ $el: HTMLElement }>("applyButton");

const kind = computed<Kind | undefined>(
  () =>
    props.panel?.kind ??
    (isKind(chosenKind.value) ? chosenKind.value : undefined)
);

const lookup = (dimension: ICubeDimension) =>
  props.paths?.find((entry) => entry.value === dimension.path.join("/"));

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

const locked = computed(
  () =>
    props.panel !== undefined &&
    picks.value === null &&
    originalPicks.value === null
);

const effectivePicks = computed(() => picks.value ?? originalPicks.value ?? []);

const maxPicks = computed(() => (kind.value === "pivot" ? 2 : 1));
const prompt = computed(() => {
  if (kind.value === "chart") return "Pick a dimension.";
  if (kind.value === "count") return "Pick the table to count.";
  return effectivePicks.value.length === 0
    ? "Pick the row dimension."
    : "Pick a column dimension, or add the panel with rows only.";
});

function reset() {
  const own = props.panel;
  chosenKind.value = undefined;
  picks.value = own ? null : [];
  searchTerm.value = "";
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
  if (isKind(next)) {
    const layout = defaultLayout(next);
    height.value = layout.height;
    width.value = layout.width;
  }
});

watch(picks, () => {
  orderPick.value = undefined;
  viewPick.value = undefined;
});

const shown = computed(() =>
  matchingPaths(
    kind.value === "count" ? targets.value : props.paths ?? [],
    searchTerm.value
  )
);

const base = computed<ICubePanel | null>(() => {
  const own = props.panel;
  if (locked.value) return own ?? null;
  if (own && picks.value === null) return own;
  const chosen = kind.value;
  if (!chosen || effectivePicks.value.length === 0) return null;
  return newPanel(
    props.panelId,
    chosen,
    effectivePicks.value.map(({ path }) => ({ path })),
    { height: height.value, width: width.value },
    resolve
  );
});

const ready = computed(() => {
  const own = base.value;
  if (!own) return false;
  return own.kind === "count"
    ? countTable(props.paths, own.path, props.root) !== null
    : panelDimensions(own).every((dimension) => lookup(dimension));
});

const orders = computed(() =>
  base.value && ready.value ? orderChoices(base.value, resolve) : []
);

const draft = computed<ICubePanel | null>(() => {
  const own = base.value;
  if (!own) return null;
  const layout = { height: height.value, width: width.value };
  if (own.kind === "count" || !ready.value) return { ...own, layout };
  const order =
    orderPick.value && orders.value.includes(orderPick.value)
      ? orderPick.value
      : own.order;
  return own.kind === "chart"
    ? { ...own, layout, order, view: viewPick.value ?? own.view }
    : { ...own, layout, order };
});

const positionLabels = computed(() => {
  const count = props.panel ? props.total : props.total + 1;
  return Array.from({ length: count }, (_, i) => `${i + 1} of ${count}`);
});

const lockedLabels = computed(() => {
  const own = props.panel;
  if (!own) return [];
  if (own.kind === "count") {
    return [
      own.path.length
        ? targets.value.find(
            (entry) => entry.path.join("/") === own.path.join("/")
          )?.label ?? own.path.join(" › ")
        : props.rootLabel ?? props.root,
    ];
  }
  return panelDimensions(own).map(
    (dimension) => lookup(dimension)?.label ?? dimension.path.join(" › ")
  );
});

const countLabel = (path: string[]) =>
  path.length
    ? targets.value.find((entry) => entry.path.join("/") === path.join("/"))
        ?.label ?? path.join(" › ")
    : props.rootLabel ?? props.root;

const countHref = (path: string[]) => {
  const target = countTable(props.paths, path, props.root);
  return target ? props.tableLink(target.tableId, target.schemaId) : "";
};

const setOrder = (label: unknown) => {
  orderPick.value = keyOf(ORDER_LABELS, label);
};
const setView = (label: unknown) => {
  viewPick.value = keyOf(VIEW_LABELS, label);
};
const setHeight = (label: unknown) => {
  height.value = keyOf(HEIGHT_LABELS, label) ?? height.value;
};
const setWidth = (label: unknown) => {
  const next = keyOf(WIDTH_LABELS, label);
  if (next !== undefined) width.value = Number(next) as Layout["width"];
};
const setPosition = (label: unknown) => {
  const at = positionLabels.value.indexOf(String(label));
  if (at >= 0) positionPick.value = at;
};

const settings = computed(() => {
  const own = draft.value;
  if (!own) return [];
  return [
    ...(orders.value.length && own.kind !== "count"
      ? [
          {
            id: "order",
            label: "Order",
            options: orders.value.map((order) => ORDER_LABELS[order]),
            value: ORDER_LABELS[own.order],
            set: setOrder,
          },
        ]
      : []),
    ...(own.kind === "chart" && ready.value
      ? [
          {
            id: "view",
            label: "View",
            options: Object.values(VIEW_LABELS),
            value: VIEW_LABELS[own.view],
            set: setView,
          },
        ]
      : []),
    {
      id: "height",
      label: "Height",
      options: Object.values(HEIGHT_LABELS),
      value: HEIGHT_LABELS[height.value],
      set: setHeight,
    },
    {
      id: "width",
      label: "Width",
      options: Object.values(WIDTH_LABELS),
      value: WIDTH_LABELS[width.value],
      set: setWidth,
    },
    {
      id: "position",
      label: "Position",
      options: positionLabels.value,
      value: positionLabels.value[positionPick.value],
      set: setPosition,
    },
  ];
});

const queryLog = ref<ICubeLogEntry[]>([]);

const previewPanel = computed<ICubePanel | null>(() =>
  draft.value ? { ...draft.value, id: `${draft.value.id}-preview` } : null
);

const previewFilter = computed(() =>
  draft.value ? props.cohort(draft.value) : undefined
);

const previewSize = computed(() => {
  const spec = props.grid;
  const layout = draft.value?.layout;
  if (!spec || !layout) return undefined;
  const columns = Math.min(layout.width, spec.columns);
  const rows = layout.height === "full" ? 2 : 1;
  return {
    width: `${columns * spec.columnWidth + (columns - 1) * spec.gap}px`,
    height: `${rows * spec.rowHeight + (rows - 1) * spec.gap}px`,
  };
});

const previewTitle = computed(() =>
  props.panel ? "Panel settings" : "Add panel"
);

async function pick(option: IDimensionPath | null | undefined) {
  if (!option) return;
  picks.value = [...effectivePicks.value, option];
  if (picks.value.length < maxPicks.value) return;
  await nextTick();
  applyButton.value?.$el.focus();
}

function clearFrom(index: number) {
  picks.value = effectivePicks.value.slice(0, index);
}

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
      <div class="flex flex-col gap-6 lg:w-96 lg:shrink-0">
        <fieldset v-if="!panel">
          <legend class="font-bold mb-2">Panel type</legend>
          <InputRadioGroup
            id="cube-panel-kind"
            :options="kinds"
            v-model="chosenKind"
          />
        </fieldset>

        <section
          v-if="kind"
          :aria-label="kind === 'count' ? 'Table' : 'Dimensions'"
        >
          <h3 class="font-bold mb-2">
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
          <template v-else>
            <ul v-if="effectivePicks.length" class="list-none m-0 p-0 mb-2">
              <li
                v-for="(picked, index) in effectivePicks"
                :key="picked.value"
                class="flex items-center gap-2"
              >
                <span v-if="kind === 'pivot'">{{
                  index ? "Columns" : "Rows"
                }}</span>
                <span class="font-bold">{{ picked.label }}</span>
                <Button
                  type="text"
                  size="small"
                  label="Change"
                  @click="clearFrom(index)"
                />
              </li>
            </ul>

            <template v-if="effectivePicks.length < maxPicks">
              <label for="cube-panel-dimension" class="block mb-2">{{
                prompt
              }}</label>
              <div v-if="error" role="alert">
                <Message id="cube-panel-root-error" invalid>{{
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
              <InputListbox
                v-else-if="paths"
                id="cube-panel-dimension"
                v-model:search="searchTerm"
                :placeholder="
                  kind === 'count' ? 'Pick a table' : 'Pick a dimension'
                "
                enableSearch
                :options="shown"
                :modelValue="null"
                @update:modelValue="pick"
              />
              <p v-else role="status">Loading</p>
            </template>
          </template>
        </section>

        <div v-if="draft" class="flex flex-col gap-4">
          <div v-for="setting in settings" :key="setting.id">
            <label
              :for="`cube-panel-${setting.id}`"
              class="block font-bold mb-1"
              >{{ setting.label }}</label
            >
            <select
              :id="`cube-panel-${setting.id}`"
              :value="setting.value"
              class="w-full bg-white text-black rounded-alt h-10 pl-3 shadow-search-input border border-transparent outline outline-1 outline-select"
              @change="setting.set(($event.target as HTMLSelectElement).value)"
            >
              <option
                v-for="option in setting.options"
                :key="option"
                :value="option"
              >
                {{ option }}
              </option>
            </select>
          </div>
        </div>
      </div>

      <div v-if="previewPanel && ready" class="min-w-0 flex-1 overflow-auto">
        <section aria-label="Preview">
          <div
            data-preview-box
            inert
            class="shrink-0"
            :class="
              previewSize
                ? ''
                : [
                    'w-full',
                    PREVIEW_WIDTH[previewPanel.layout.width],
                    PREVIEW_HEIGHT[previewPanel.layout.height],
                  ]
            "
            :style="previewSize"
          >
            <CubePanel
              v-if="previewPanel.kind === 'chart'"
              :root="root"
              :panel="previewPanel"
              :filter="previewFilter"
              :query="query"
              :columns="resolve(previewPanel.dimension)"
              @log="queryLog = $event"
            />
            <CubeCountPanel
              v-else-if="previewPanel.kind === 'count'"
              :root="root"
              :panel="previewPanel"
              :filter="previewFilter"
              :query="query"
              :label="countLabel(previewPanel.path)"
              :href="countHref(previewPanel.path)"
              @log="queryLog = $event"
            />
            <CubePivotPanel
              v-else
              :root="root"
              :panel="previewPanel"
              :filter="previewFilter"
              :query="query"
              :resolve="resolve"
              :paths="paths ?? []"
              @log="queryLog = $event"
            />
          </div>
        </section>
        <section aria-label="Query" class="mt-2">
          <CubeQueryLog id="cube-panel-preview-query" :log="queryLog" />
        </section>
      </div>
    </div>

    <template #footer>
      <div class="py-4 flex items-center gap-4">
        <Button v-if="panel" type="text" label="Remove panel" @click="remove" />
        <div class="ml-auto flex gap-4">
          <Button type="secondary" label="Cancel" @click="visible = false" />
          <Button
            ref="applyButton"
            :label="panel ? 'Apply' : 'Add panel'"
            :disabled="draft === null"
            @click="apply"
          />
        </div>
      </div>
    </template>
  </Modal>
</template>
