<script setup lang="ts">
import { computed, ref, watch } from "vue";
import type { IColumn } from "../../../../metadata-utils/src/types";
import type { ICubeDimension, ICubePanel } from "../../../types/cube";
import type {
  IDimensionNode,
  INavigationNode,
} from "../../utils/cube/dimensionNodes";
import {
  buildRootFilter,
  type ResolveDimension,
} from "../../utils/cube/filter";
import type { ICubeColumn } from "../../utils/cube/leaf";
import Button from "../Button.vue";
import Message from "../Message.vue";
import ActiveFilterBar from "./ActiveFilterBar.vue";
import AddPanelDialog from "./AddPanelDialog.vue";
import CubePanel from "./CubePanel.vue";
import CubePivotPanel from "./CubePivotPanel.vue";

type Kind = ICubePanel["kind"];
type Part = "chart" | "rows" | "columns";
type Selected = (string | null)[];

interface ICubePage {
  query: (query: string, signal: AbortSignal) => Promise<unknown>;
  rootTables: string[];
  loadRoot: (rootTableId: string) => Promise<IDimensionNode[]>;
  loadChildren: (node: INavigationNode) => Promise<IDimensionNode[]>;
}

interface IOffsets {
  chart: number;
  rows: number;
  columns: number;
}

type DialogState =
  | { open: false }
  | { open: true; panelId: string | null; rootTableId: string | null };

const props = defineProps<ICubePage>();

const panels = defineModel<ICubePanel[]>("panels", { default: () => [] });

const trees = ref<Record<string, IDimensionNode[]>>({});
const rootErrors = ref<Record<string, string>>({});
const pending = ref(0);
const dialog = ref<DialogState>({ open: false });
const offsets = ref<Record<string, IOffsets>>({});

const started = new Map<string, Promise<void>>();

function describeError(reason: unknown): string {
  return reason instanceof Error ? reason.message : String(reason);
}

function once(
  key: string,
  run: () => Promise<void>,
  fail: (message: string) => void
): Promise<void> {
  const running = started.get(key);
  if (running) return running;
  const promise = run().catch((reason) => {
    console.error(`Cube page could not load ${key}`, reason);
    started.delete(key);
    fail(describeError(reason));
  });
  started.set(key, promise);
  return promise;
}

function ensureRoot(rootTableId: string): Promise<void> {
  if (trees.value[rootTableId]) return Promise.resolve();
  delete rootErrors.value[rootTableId];
  return once(
    rootTableId,
    async () => {
      trees.value[rootTableId] = await props.loadRoot(rootTableId);
    },
    (message) => {
      rootErrors.value[rootTableId] = message;
    }
  );
}

function nodeAt(
  rootTableId: string,
  path: string[]
): INavigationNode | undefined {
  let nodes: IDimensionNode[] | null | undefined = trees.value[rootTableId];
  let found: IDimensionNode | undefined;
  for (const id of path) {
    found = nodes?.find((node) => node.id === id);
    nodes = found?.kind === "navigation" ? found.children : null;
  }
  return found?.kind === "navigation" ? found : undefined;
}

function expand(rootTableId: string, path: string[]): Promise<void> {
  const node = nodeAt(rootTableId, path);
  if (!node || node.children !== null) return Promise.resolve();
  node.error = undefined;
  return once(
    `${rootTableId}/${path.join("/")}`,
    async () => {
      node.children = await props.loadChildren(node);
    },
    (message) => {
      node.error = message;
    }
  );
}

async function ensureDimension(dimension: ICubeDimension) {
  await ensureRoot(dimension.rootTableId);
  for (let depth = 1; depth < dimension.path.length; depth++) {
    await expand(dimension.rootTableId, dimension.path.slice(0, depth));
  }
}

function dimensionsOf(panel: ICubePanel): ICubeDimension[] {
  return panel.kind === "chart"
    ? [panel.dimension]
    : [
        panel.rows,
        ...(panel.columns ? [panel.columns] : []),
        ...panel.expanded.map((entry) => entry.by),
      ];
}

function rootOf(panel: ICubePanel): string {
  return panel.kind === "chart"
    ? panel.dimension.rootTableId
    : panel.rows.rootTableId;
}

async function prepare(panel: ICubePanel) {
  pending.value++;
  try {
    await Promise.all(dimensionsOf(panel).map(ensureDimension));
  } finally {
    pending.value--;
  }
}

watch(
  () => JSON.stringify(panels.value.flatMap(dimensionsOf)),
  () => panels.value.forEach(prepare),
  { immediate: true }
);

function toColumn(node: IDimensionNode): ICubeColumn {
  const { id, label, columnType } = node;
  return node.kind === "navigation"
    ? {
        id,
        label,
        columnType,
        refSchemaId: node.refSchemaId,
        refTableId: node.refTableId,
      }
    : { id, label, columnType, keyIds: node.keyIds, hasName: node.hasName };
}

function resolveColumns(dimension: ICubeDimension): IColumn[] | null {
  const columns: IColumn[] = [];
  let nodes: IDimensionNode[] | null | undefined =
    trees.value[dimension.rootTableId];
  for (const id of dimension.path) {
    const node: IDimensionNode | undefined = nodes?.find(
      (entry) => entry.id === id
    );
    if (!node) return null;
    columns.push(toColumn(node));
    nodes = node.kind === "navigation" ? node.children : null;
  }
  return columns;
}

const resolve: ResolveDimension = (dimension) => {
  const columns = resolveColumns(dimension);
  if (!columns) {
    throw new Error(`Dimension ${dimension.path.join(" > ")} is not loaded`);
  }
  return columns;
};

const isReady = (panel: ICubePanel) =>
  dimensionsOf(panel).every((dimension) => resolveColumns(dimension) !== null);

const filters = computed(() => {
  const ready = panels.value.filter(isReady);
  return Object.fromEntries(
    ready.map((panel) => [panel.id, buildRootFilter(ready, panel.id, resolve)])
  );
});

function problemOf(panel: ICubePanel): string {
  const root = rootOf(panel);
  const error = rootErrors.value[root];
  return error
    ? `Could not load the table ${root}. ${error}`
    : `${titleOf(
        panel
      )} is no longer in ${root}. Remove the panel and add it again.`;
}

function nextId(): string {
  const used = panels.value.map((panel) => Number(panel.id.slice(1)) || 0);
  return `p${Math.max(0, ...used) + 1}`;
}

function buildPanel(
  id: string,
  kind: Kind,
  dimensions: ICubeDimension[]
): ICubePanel {
  const [first, second] = dimensions as [ICubeDimension, ICubeDimension?];
  return kind === "chart"
    ? {
        id,
        kind,
        dimension: first,
        view: "chart",
        drill: [],
        selected: [],
      }
    : {
        id,
        kind,
        rows: first,
        ...(second ? { columns: second } : {}),
        expanded: [],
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
  delete offsets.value[id];
}

function submit(kind: Kind, dimensions: ICubeDimension[]) {
  const target = dialog.value.open ? dialog.value.panelId : null;
  if (target === null) {
    panels.value = [...panels.value, buildPanel(nextId(), kind, dimensions)];
    return;
  }
  delete offsets.value[target];
  replace(buildPanel(target, kind, dimensions));
}

function openDialog(panelId: string | null = null) {
  const own = panels.value.find((panel) => panel.id === panelId);
  dialog.value = {
    open: true,
    panelId,
    rootTableId: own ? rootOf(own) : null,
  };
}

function pickRoot(rootTableId: string) {
  if (dialog.value.open) dialog.value.rootTableId = rootTableId;
  ensureRoot(rootTableId);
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
  return own ? { kind: own.kind, rootTableId: rootOf(own) } : undefined;
});

const dialogNodes = computed(() => {
  const root = dialog.value.open ? dialog.value.rootTableId : null;
  return root ? trees.value[root] ?? null : null;
});

const dialogError = computed(() => {
  const root = dialog.value.open ? dialog.value.rootTableId : null;
  return root ? rootErrors.value[root] : undefined;
});

function offsetsOf(id: string): IOffsets {
  return offsets.value[id] ?? { chart: 0, rows: 0, columns: 0 };
}

function setOffset(id: string, part: Part, offset: number) {
  offsets.value[id] = { ...offsetsOf(id), [part]: offset };
}

interface ITarget {
  panelId: string;
  part: Part;
  id: string | null;
}

function selectionsOf(
  panel: ICubePanel
): { part: Part; dimension: ICubeDimension; selected: Selected }[] {
  if (panel.kind === "chart") {
    return [
      { part: "chart", dimension: panel.dimension, selected: panel.selected },
    ];
  }
  return [
    { part: "rows", dimension: panel.rows, selected: panel.selected.rows },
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
  const groups = new Map<
    string,
    { id: string; label: string; filters: { key: string; label: string }[] }
  >();
  for (const panel of panels.value.filter(isReady)) {
    const rootTableId = rootOf(panel);
    for (const { part, dimension, selected } of selectionsOf(panel)) {
      const columns = resolve(dimension);
      const dimensionLabel = columns.map((column) => column.label).join(" > ");
      for (const id of selected) {
        const key = JSON.stringify([panel.id, part, id]);
        targets.set(key, { panelId: panel.id, part, id });
        const group = groups.get(rootTableId) ?? {
          id: rootTableId,
          label: rootTableId,
          filters: [],
        };
        group.filters.push({
          key,
          label: `${dimensionLabel}: ${valueLabel(
            columns,
            id,
            labels.value[JSON.stringify([panel.id, part])]
          )}`,
        });
        groups.set(rootTableId, group);
      }
    }
  }
  return { groups: [...groups.values()], targets };
});

function removeFilter(key: string) {
  const target = activeFilters.value.targets.get(key);
  const panel = panels.value.find((entry) => entry.id === target?.panelId);
  if (!target || !panel) return;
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
  return dimensionsOf(panel)[0]!.path.join(" > ");
}
</script>

<template>
  <div class="flex flex-col gap-4">
    <div class="flex items-center gap-4">
      <Button label="Add panel" icon="plus" @click="openDialog()" />
    </div>

    <ActiveFilterBar :groups="activeFilters.groups" @remove="removeFilter" />

    <p v-if="panels.length === 0" class="text-record-value">
      No panels yet. Add a chart or a pivot table to start.
    </p>

    <template v-for="panel in panels" :key="panel.id">
      <template v-if="isReady(panel)">
        <CubePanel
          v-if="panel.kind === 'chart'"
          :panel="panel"
          :filter="filters[panel.id]"
          :query="query"
          :columns="resolve(panel.dimension)"
          :offset="offsetsOf(panel.id).chart"
          @update:panel="replace"
          @update:offset="setOffset(panel.id, 'chart', $event)"
          @labels="setLabels(panel.id, 'chart', $event)"
        >
          <template #actions>
            <Button
              type="text"
              size="small"
              label="Change dimension"
              @click="openDialog(panel.id)"
            />
            <Button
              type="text"
              size="small"
              label="Remove panel"
              @click="remove(panel.id)"
            />
          </template>
        </CubePanel>
        <CubePivotPanel
          v-else
          :panel="panel"
          :filter="filters[panel.id]"
          :query="query"
          :resolve="resolve"
          :nodes="trees[panel.rows.rootTableId] ?? []"
          :rowOffset="offsetsOf(panel.id).rows"
          :columnOffset="offsetsOf(panel.id).columns"
          @update:panel="replace"
          @update:rowOffset="setOffset(panel.id, 'rows', $event)"
          @labels="(part, found) => setLabels(panel.id, part, found)"
          @update:columnOffset="setOffset(panel.id, 'columns', $event)"
          @expandNode="expand(panel.rows.rootTableId, $event)"
        >
          <template #actions>
            <Button
              type="text"
              size="small"
              label="Change dimension"
              @click="openDialog(panel.id)"
            />
            <Button
              type="text"
              size="small"
              label="Remove panel"
              @click="remove(panel.id)"
            />
          </template>
        </CubePivotPanel>
      </template>
      <section
        v-else
        class="flex flex-wrap items-center gap-x-4 gap-y-1 border border-theme rounded-3px p-4 bg-content text-record-value"
        :aria-label="titleOf(panel)"
      >
        <p v-if="pending > 0" role="status" class="mr-auto">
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
        <Button
          type="text"
          size="small"
          label="Change dimension"
          @click="openDialog(panel.id)"
        />
        <Button
          type="text"
          size="small"
          label="Remove panel"
          @click="remove(panel.id)"
        />
      </section>
    </template>

    <AddPanelDialog
      v-model:visible="dialogVisible"
      :rootTables="rootTables"
      :nodes="dialogNodes"
      :error="dialogError"
      :change="dialogChange"
      @pickRoot="pickRoot"
      @expand="expand"
      @submit="submit"
    />
  </div>
</template>
