<script setup lang="ts">
import { createReusableTemplate } from "@vueuse/core";
import { computed, nextTick, ref, useTemplateRef, watch } from "vue";
import type { IColumn } from "../../../../metadata-utils/src/types";
import type {
  CubePageState,
  ICubeDimension,
  ICubeLayout,
  ICubePanel,
} from "../../../types/cube";
import { countTable } from "../../utils/cube/count";
import { defaultOrder, orderChoices } from "../../utils/cube/panel";
import type { IDimensionPath } from "../../utils/cube/dimensionNodes";
import {
  buildRootFilter,
  type ResolveDimension,
} from "../../utils/cube/filter";
import { describeError, type CubeQuery } from "../../composables/useCubeLoad";
import { defaultLayout, movePanel } from "../../utils/cube/layout";
import Button from "../Button.vue";
import InputListbox from "../input/Listbox.vue";
import Message from "../Message.vue";
import TextNoResultsMessage from "../text/NoResultsMessage.vue";
import ActiveFilterBar from "./ActiveFilterBar.vue";
import AddPanelDialog from "./AddPanelDialog.vue";
import CubeCountPanel from "./CubeCountPanel.vue";
import CubePanel from "./CubePanel.vue";
import CubePanelMenu from "./CubePanelMenu.vue";
import BaseIcon from "../BaseIcon.vue";
import CubePivotPanel from "./CubePivotPanel.vue";

type Kind = ICubePanel["kind"];
type Part = "chart" | "rows" | "columns";
type Selected = (string | null)[];

interface ICubePage {
  query: CubeQuery;
  rootTables: { id: string; label: string }[];
  loadPaths: (rootTableId: string) => Promise<IDimensionPath[]>;
  tableLink: (tableId: string, schemaId?: string) => string;
}

type DialogState = { open: false } | { open: true; panelId: string | null };

const DRAG_TYPE = "application/x-cube-panel";

const BOX_CLASSES = {
  height: { full: "row-span-2", half: "" },
  width: { 1: "", 2: "md:col-span-2", 3: "md:col-span-2 lg:col-span-3" },
};

const props = defineProps<ICubePage>();

const state = defineModel<CubePageState>({ required: true });
const root = computed(() => state.value.root);
const panels = computed({
  get: () => state.value.panels,
  set: (next: ICubePanel[]) => {
    state.value = { ...state.value, panels: next };
  },
});
const rootField = useTemplateRef<HTMLElement>("rootField");
const grid = useTemplateRef<HTMLElement>("grid");
const confirmButton = useTemplateRef<{ $el: HTMLElement }>("confirmButton");

const pathsByRoot = ref<Record<string, IDimensionPath[]>>({});
const rootErrors = ref<Record<string, string>>({});
const pendingRoot = ref<string | null>(null);
const dialog = ref<DialogState>({ open: false });
const dragging = ref<string | null>(null);
const focusAfterMove = ref<string | null>(null);
const [DefineActions, ReuseActions] = createReusableTemplate<{
  panel: ICubePanel;
  index: number;
}>();

const started = new Map<string, Promise<void>>();

function ensureRoot(rootTableId: string): Promise<void> {
  if (pathsByRoot.value[rootTableId]) return Promise.resolve();
  const running = started.get(rootTableId);
  if (running) return running;
  delete rootErrors.value[rootTableId];
  const promise = props
    .loadPaths(rootTableId)
    .then((loaded) => {
      pathsByRoot.value[rootTableId] = loaded;
    })
    .catch((reason) => {
      console.error(`Cube page could not load ${rootTableId}`, reason);
      started.delete(rootTableId);
      rootErrors.value[rootTableId] = describeError(reason);
    });
  started.set(rootTableId, promise);
  return promise;
}

function dimensionsOf(panel: ICubePanel): ICubeDimension[] {
  if (panel.kind === "count") return [];
  return panel.kind === "chart"
    ? [panel.dimension]
    : [...panel.rows, ...(panel.columns ? [panel.columns] : [])];
}

const rootPaths = computed(() =>
  root.value ? pathsByRoot.value[root.value] ?? null : null
);
const rootError = computed(() =>
  root.value ? rootErrors.value[root.value] : undefined
);
const unknownRoot = computed(
  () =>
    root.value !== null &&
    props.rootTables.length > 0 &&
    !props.rootTables.some((table) => table.id === root.value)
);
const loading = computed(
  () =>
    root.value !== null &&
    !unknownRoot.value &&
    rootPaths.value === null &&
    !rootError.value
);
const rootOptions = computed(() =>
  props.rootTables.map(({ id, label }) => ({ value: id, label }))
);
const rootOption = computed(
  () => rootOptions.value.find((option) => option.value === root.value) ?? null
);
const rootLabel = computed(() => rootOption.value?.label ?? root.value ?? "");

watch(
  [root, unknownRoot],
  ([next, unknown]) => {
    if (next && !unknown) ensureRoot(next);
  },
  { immediate: true }
);

watch(root, () => {
  labels.value = {};
});

watch([root, () => panels.value.length === 0], () => {
  pendingRoot.value = null;
});

function resolveColumns(dimension: ICubeDimension): IColumn[] | null {
  const value = dimension.path.join("/");
  return (
    rootPaths.value?.find((entry) => entry.value === value)?.columns ?? null
  );
}

const resolve: ResolveDimension = (dimension) => {
  const columns = resolveColumns(dimension);
  if (!columns) {
    throw new Error(`Dimension ${dimension.path.join(" > ")} is not loaded`);
  }
  return columns;
};

const countTarget = (panel: Extract<ICubePanel, { kind: "count" }>) =>
  countTable(rootPaths.value, panel.path, root.value);

const isReady = (panel: ICubePanel) =>
  panel.kind === "count"
    ? countTarget(panel) !== null
    : dimensionsOf(panel).every(
        (dimension) => resolveColumns(dimension) !== null
      );

const filters = computed(() => {
  const ready = panels.value.filter(isReady);
  return Object.fromEntries(
    ready.map((panel) => [panel.id, buildRootFilter(ready, panel.id, resolve)])
  );
});

function labelOf({ path }: ICubeDimension): string {
  const known = rootPaths.value ?? [];
  return path
    .map((id, depth) => {
      const prefix = path.slice(0, depth + 1).join("/");
      const found = known.find(
        (entry) => entry.path.slice(0, depth + 1).join("/") === prefix
      );
      return found?.columns[depth]?.label ?? id;
    })
    .join(" › ");
}

function problemOf(panel: ICubePanel): string {
  if (rootError.value) {
    return `Could not load the table ${root.value}. ${rootError.value}`;
  }
  const missing = dimensionsOf(panel).find(
    (dimension) => resolveColumns(dimension) === null
  );
  const name = missing ? labelOf(missing) : titleOf(panel);
  return `${name} cannot be shown here. It may lie more than three tables deep, run round a link back to where it started, or be hidden from you. Remove the panel and add it again.`;
}

function nextId(): string {
  const used = panels.value.map((panel) => Number(panel.id.slice(1)) || 0);
  return `p${Math.max(0, ...used) + 1}`;
}

function buildPanel(
  id: string,
  kind: Kind,
  dimensions: ICubeDimension[],
  layout: ICubeLayout
): ICubePanel {
  const [first, second] = dimensions;
  if (!first) throw new Error("A panel needs a dimension");
  if (kind === "count") return { id, layout, kind, path: first.path };
  const order = defaultOrder(resolve(first));
  return kind === "chart"
    ? {
        id,
        layout,
        kind,
        dimension: first,
        view: "chart",
        drill: [],
        order,
        selected: [],
      }
    : {
        id,
        layout,
        kind,
        rows: [first],
        ...(second ? { columns: second } : {}),
        order,
        selected: { rows: [], columns: [] },
      };
}

function replace(panel: ICubePanel) {
  panels.value = panels.value.map((entry) =>
    entry.id === panel.id ? panel : entry
  );
}

function remove(id: string) {
  panels.value = panels.value.filter((panel) => panel.id !== id);
}

function submit(kind: Kind, dimensions: ICubeDimension[]) {
  const target = dialog.value.open ? dialog.value.panelId : null;
  if (target === null) {
    panels.value = [
      ...panels.value,
      buildPanel(nextId(), kind, dimensions, defaultLayout(kind)),
    ];
    return;
  }
  const own = panels.value.find((panel) => panel.id === target);
  replace(
    buildPanel(target, kind, dimensions, own?.layout ?? defaultLayout(kind))
  );
}

function startDrag(id: string, event: DragEvent) {
  dragging.value = id;
  const transfer = event.dataTransfer;
  if (!transfer) return;
  transfer.setData(DRAG_TYPE, id);
  transfer.effectAllowed = "move";
  const box =
    event.target instanceof Element
      ? event.target.closest("[data-panel-id]")
      : null;
  if (box) transfer.setDragImage(box, 0, 0);
}

function allowDrop(event: DragEvent) {
  if (dragging.value !== null) event.preventDefault();
}

function drop(onId: string) {
  const id = dragging.value;
  dragging.value = null;
  if (id === null || id === onId) return;
  panels.value = movePanel(
    panels.value,
    id,
    panels.value.findIndex((panel) => panel.id === onId)
  );
}

function moveBy(id: string, direction: -1 | 1) {
  const at = panels.value.findIndex((panel) => panel.id === id);
  focusAfterMove.value = id;
  panels.value = movePanel(panels.value, id, at + direction);
}

watch(
  panels,
  () => {
    const id = focusAfterMove.value;
    focusAfterMove.value = null;
    if (id === null) return;
    grid.value
      ?.querySelector<HTMLElement>(
        `[data-panel-id="${CSS.escape(id)}"] [data-panel-options]`
      )
      ?.focus();
  },
  { flush: "post" }
);

function openDialog(panelId: string | null = null) {
  dialog.value = { open: true, panelId };
}

function focusRootSelect() {
  rootField.value?.querySelector<HTMLElement>("#cube-page-root")?.focus();
}

async function requestRoot(option: { value: string } | null | undefined) {
  const next = option?.value;
  if (!next) return;
  if (next === root.value) {
    pendingRoot.value = null;
    return;
  }
  if (panels.value.length === 0) {
    state.value = { root: next, panels: [] };
    return;
  }
  pendingRoot.value = next;
  await nextTick();
  confirmButton.value?.$el.focus();
}

function confirmRoot() {
  const next = pendingRoot.value;
  if (next !== null) state.value = { root: next, panels: [] };
  pendingRoot.value = null;
  nextTick(focusRootSelect);
}

function keepRoot() {
  pendingRoot.value = null;
  nextTick(focusRootSelect);
}

const pendingMessage = computed(() => {
  const count = panels.value.length;
  const target =
    rootOptions.value.find((option) => option.value === pendingRoot.value)
      ?.label ?? pendingRoot.value;
  return `Changing the root table to ${target} removes ${count} ${
    count === 1 ? "panel" : "panels"
  } and their selections.`;
});

function retry() {
  if (root.value) ensureRoot(root.value);
}

const dialogVisible = computed({
  get: () => dialog.value.open,
  set: (open) => {
    if (!open) dialog.value = { open: false };
  },
});

const dialogChange = computed(() => {
  const state = dialog.value;
  const own = state.open
    ? panels.value.find((panel) => panel.id === state.panelId)
    : undefined;
  return own ? { kind: own.kind } : undefined;
});

interface ITarget {
  panelId: string;
  part: Part;
  id: string | null;
}

function selectionsOf(
  panel: ICubePanel
): { part: Part; dimension: ICubeDimension; selected: Selected }[] {
  if (panel.kind === "count") return [];
  if (panel.kind === "chart") {
    return [
      { part: "chart", dimension: panel.dimension, selected: panel.selected },
    ];
  }
  return [
    {
      part: "rows",
      dimension: panel.rows[0],
      selected: panel.selected.rows,
    },
    ...(panel.columns
      ? [
          {
            part: "columns" as const,
            dimension: panel.columns,
            selected: panel.selected.columns,
          },
        ]
      : []),
  ];
}

const labels = ref<Record<string, Record<string, string>>>({});

function setLabels(panelId: string, part: Part, found: Record<string, string>) {
  const key = JSON.stringify([panelId, part]);
  labels.value[key] = { ...labels.value[key], ...found };
}

function valueLabel(
  columns: IColumn[],
  id: string | null,
  known: Record<string, string> = {}
): string {
  if (id === null) return "none";
  if (known[id] !== undefined) return known[id];
  const leaf = columns[columns.length - 1];
  if (leaf?.columnType.startsWith("BOOL")) return id === "true" ? "Yes" : "No";
  return id;
}

const activeFilters = computed(() => {
  const targets = new Map<string, ITarget>();
  const filters: { key: string; label: string }[] = [];
  for (const panel of panels.value.filter(isReady)) {
    for (const { part, dimension, selected } of selectionsOf(panel)) {
      const columns = resolve(dimension);
      const dimensionLabel = columns.map((column) => column.label).join(" > ");
      for (const id of selected) {
        const key = JSON.stringify([panel.id, part, id]);
        targets.set(key, { panelId: panel.id, part, id });
        filters.push({
          key,
          label: `${dimensionLabel}: ${valueLabel(
            columns,
            id,
            labels.value[JSON.stringify([panel.id, part])]
          )}`,
        });
      }
    }
  }
  const id = root.value;
  return {
    groups:
      id !== null && filters.length
        ? [{ id, label: rootLabel.value, filters }]
        : [],
    targets,
  };
});

function clearFilters() {
  panels.value = panels.value.map((panel) =>
    panel.kind === "chart"
      ? { ...panel, selected: [] }
      : panel.kind === "pivot"
      ? { ...panel, selected: { rows: [], columns: [] } }
      : panel
  );
}

function removeFilter(key: string) {
  const target = activeFilters.value.targets.get(key);
  const panel = panels.value.find((entry) => entry.id === target?.panelId);
  if (!target || !panel || panel.kind === "count") return;
  const without = (selected: Selected) =>
    selected.filter((id) => id !== target.id);
  replace(
    panel.kind === "chart"
      ? { ...panel, selected: without(panel.selected) }
      : {
          ...panel,
          selected: {
            ...panel.selected,
            [target.part]: without(
              target.part === "columns"
                ? panel.selected.columns
                : panel.selected.rows
            ),
          },
        }
  );
}

function titleOf(panel: ICubePanel): string {
  if (panel.kind === "count") {
    return panel.path.length ? labelOf(panel) : rootLabel.value;
  }
  return dimensionsOf(panel)[0]?.path.join(" > ") ?? "";
}

function hrefOf(panel: Extract<ICubePanel, { kind: "count" }>): string {
  const target = countTarget(panel);
  return target ? props.tableLink(target.tableId, target.schemaId) : "";
}
</script>

<template>
  <div class="flex flex-col gap-4">
    <div class="flex flex-wrap items-end gap-4">
      <div ref="rootField" class="min-w-64">
        <label
          for="cube-page-root"
          class="block font-bold mb-2 text-record-value"
          >Root table</label
        >
        <InputListbox
          id="cube-page-root"
          :options="rootOptions"
          :modelValue="rootOption"
          placeholder="Pick a root table"
          @update:modelValue="requestRoot"
        />
      </div>
      <Button
        label="Add panel"
        icon="plus"
        :disabled="root === null || unknownRoot"
        @click="openDialog()"
      />
    </div>

    <Message v-if="unknownRoot" id="cube-root-unknown" invalid>
      Table {{ root }} does not exist or has no counts. Pick another root table.
    </Message>

    <div
      v-if="pendingRoot !== null"
      id="cube-root-change"
      role="group"
      aria-labelledby="cube-root-change-question"
      class="flex flex-wrap items-center gap-4"
    >
      <Message id="cube-root-change-message" class="mr-auto">
        <span id="cube-root-change-question">{{ pendingMessage }}</span>
      </Message>
      <Button
        ref="confirmButton"
        type="secondary"
        size="small"
        label="Change root table"
        @click="confirmRoot"
      />
      <Button
        type="text"
        size="small"
        :label="`Keep ${rootLabel}`"
        @click="keepRoot"
      />
    </div>

    <ActiveFilterBar
      :groups="activeFilters.groups"
      @remove="removeFilter"
      @clearAll="clearFilters"
    />

    <TextNoResultsMessage
      v-if="panels.length === 0"
      :label="
        root === null
          ? 'Pick a root table to start.'
          : 'No panels yet. Add a chart, a pivot table or a count tile to start.'
      "
    />

    <DefineActions v-slot="{ panel, index }">
      <span
        draggable="true"
        title="Drag to move"
        class="cursor-grab p-1"
        aria-hidden="true"
        @dragstart="startDrag(panel.id, $event)"
        @dragend="dragging = null"
      >
        <BaseIcon name="drag" :width="16" />
      </span>
      <CubePanelMenu
        :layout="panel.layout"
        :first="index === 0"
        :last="index === panels.length - 1"
        :view="
          panel.kind === 'chart' && isReady(panel) ? panel.view : undefined
        "
        :order="panel.kind !== 'count' ? panel.order : undefined"
        :orders="
          panel.kind !== 'count' && isReady(panel)
            ? orderChoices(panel, resolve)
            : undefined
        "
        :canChangeDimension="panel.kind === 'chart'"
        @update:layout="replace({ ...panel, layout: $event })"
        @update:view="
          panel.kind === 'chart' && replace({ ...panel, view: $event })
        "
        @update:order="
          panel.kind !== 'count' && replace({ ...panel, order: $event })
        "
        @changeDimension="openDialog(panel.id)"
        @move="moveBy(panel.id, $event)"
        @remove="remove(panel.id)"
      />
    </DefineActions>

    <div
      v-if="root !== null"
      ref="grid"
      data-panel-grid
      class="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 grid-flow-dense auto-rows-[22rem] gap-4"
    >
      <div
        v-for="(panel, index) in panels"
        :key="panel.id"
        :data-panel-id="panel.id"
        class="min-w-0 min-h-0"
        :class="[
          BOX_CLASSES.height[panel.layout.height],
          BOX_CLASSES.width[panel.layout.width],
          dragging === panel.id ? 'opacity-50' : '',
        ]"
        @dragover="allowDrop"
        @drop.prevent="drop(panel.id)"
      >
        <template v-if="isReady(panel)">
          <CubePanel
            v-if="panel.kind === 'chart'"
            :root="root"
            :panel="panel"
            :filter="filters[panel.id]"
            :query="query"
            :columns="resolve(panel.dimension)"
            @update:panel="replace"
            @labels="setLabels(panel.id, 'chart', $event)"
          >
            <template #actions>
              <ReuseActions :panel="panel" :index="index" />
            </template>
          </CubePanel>
          <CubeCountPanel
            v-else-if="panel.kind === 'count'"
            :root="root"
            :panel="panel"
            :filter="filters[panel.id]"
            :query="query"
            :label="titleOf(panel)"
            :href="hrefOf(panel)"
          >
            <template #actions>
              <ReuseActions :panel="panel" :index="index" />
            </template>
          </CubeCountPanel>
          <CubePivotPanel
            v-else
            :root="root"
            :panel="panel"
            :filter="filters[panel.id]"
            :query="query"
            :resolve="resolve"
            :paths="rootPaths ?? []"
            @update:panel="replace"
            @labels="(part, found) => setLabels(panel.id, part, found)"
          >
            <template #actions>
              <ReuseActions :panel="panel" :index="index" />
            </template>
          </CubePivotPanel>
        </template>
        <section
          v-else
          class="flex h-full flex-wrap content-start items-start gap-x-4 gap-y-1 border border-theme rounded-3px p-4 bg-content text-record-value"
          :aria-label="titleOf(panel)"
        >
          <p v-if="loading" role="status" class="mr-auto">
            Loading {{ titleOf(panel) }}
          </p>
          <Message
            v-else
            :id="`cube-panel-${panel.id}-problem`"
            class="mr-auto"
            invalid
          >
            {{ problemOf(panel) }}
          </Message>
          <ReuseActions :panel="panel" :index="index" />
        </section>
      </div>
    </div>

    <AddPanelDialog
      v-model:visible="dialogVisible"
      :paths="rootPaths"
      :rootLabel="rootLabel"
      :error="rootError"
      :change="dialogChange"
      @retry="retry"
      @submit="submit"
    />
  </div>
</template>
