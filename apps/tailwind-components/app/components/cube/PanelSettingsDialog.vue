<script setup lang="ts">
import { computed, nextTick, ref, useTemplateRef, watch } from "vue";
import type {
  CubeOrder,
  GridSpec,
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
  validOrder,
} from "../../utils/cube/panel";
import Button from "../Button.vue";
import InputRadioGroup from "../input/RadioGroup.vue";
import InputString from "../input/String.vue";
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

const DEFAULT_GRID: GridSpec = {
  columns: 3,
  columnWidth: 360,
  gap: 16,
  rowHeight: 176,
};
const ROWS = { full: 4, half: 2, quarter: 1 } as const;

interface IPanelSettingsDialog {
  root: string;
  paths: IDimensionPath[] | null;
  rootLabel?: string;
  error?: string;
  query: CubeQuery;
  cohort: (draft: ICubePanel) => CubeFilter | undefined;
  panel?: ICubePanel;
  panelId: string;
  total: number;
  position?: number;
  grid?: GridSpec;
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
const VIEW_KEYS = ["chart", "table"] as const;
const VIEW_LABELS = { chart: "Chart", table: "Table" } as const;
const HEIGHT_KEYS = ["full", "half", "quarter"] as const;
const HEIGHT_LABELS: Record<Layout["height"], string> = {
  full: "Full",
  half: "Half",
  quarter: "Quarter",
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
  const wanted = { ...own, layout, order: orderPick.value ?? own.order };
  return validOrder(
    own.kind === "chart"
      ? { ...wanted, view: viewPick.value ?? own.view }
      : wanted,
    resolve
  );
});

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

const queryLog = ref<ICubeLogEntry[]>([]);

const previewPanel = computed<ICubePanel | null>(() =>
  draft.value ? { ...draft.value, id: `${draft.value.id}-preview` } : null
);

const previewFilter = computed(() =>
  draft.value ? props.cohort(draft.value) : undefined
);

const previewSize = computed(() => {
  const spec = props.grid ?? DEFAULT_GRID;
  const layout = draft.value?.layout;
  if (!layout) return undefined;
  const columns = Math.min(layout.width, spec.columns);
  const rows = ROWS[layout.height];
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

const listOptions = computed(() =>
  shown.value.map(({ value, label }) => ({ value, label }))
);

function choose(value: unknown) {
  const option = (
    kind.value === "count" ? targets.value : props.paths ?? []
  ).find((entry) => entry.value === value);
  if (option) picks.value = [option];
}

const onSetting = (setting: ISetting, event: Event) => {
  if (event.target instanceof HTMLSelectElement) {
    setting.set(event.target.value);
  }
};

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
          <template v-else-if="kind !== 'pivot'">
            <div v-if="error" role="alert">
              <Message id="cube-panel-root-error" invalid>{{ error }}</Message>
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
            <template v-else-if="paths">
              <label for="cube-panel-search" class="sr-only">{{
                kind === "count" ? "Search tables" : "Search dimensions"
              }}</label>
              <InputString
                id="cube-panel-search"
                v-model="searchTerm"
                type="search"
                :placeholder="
                  kind === 'count' ? 'Search tables' : 'Search dimensions'
                "
              />
              <div class="mt-2 max-h-[50vh] overflow-auto">
                <InputRadioGroup
                  id="cube-panel-dimension"
                  :options="listOptions"
                  :modelValue="effectivePicks[0]?.value"
                  @update:modelValue="choose"
                />
              </div>
            </template>
            <p v-else role="status">Loading</p>
          </template>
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
                v-else-if="paths && paths.length === 0"
                label="No dimensions to pick here. You may not be allowed to see counts for this table."
              />
              <InputListbox
                v-else-if="paths"
                id="cube-panel-dimension"
                v-model:search="searchTerm"
                placeholder="Pick a dimension"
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
              @change="onSetting(setting, $event)"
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
          <div data-preview-box inert class="shrink-0" :style="previewSize">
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
              href=""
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
