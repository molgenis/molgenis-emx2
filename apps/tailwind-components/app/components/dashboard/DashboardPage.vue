<script setup lang="ts">
import {
  createReusableTemplate,
  useEventListener,
  usePreferredReducedMotion,
} from "@vueuse/core";
import {
  computed,
  nextTick,
  onBeforeUnmount,
  ref,
  useTemplateRef,
  watch,
} from "vue";
import type { IColumn } from "../../../../metadata-utils/src/types";
import type {
  DashboardState,
  GridSpec,
  IDashboardDimension,
  IDashboardPanel,
} from "../../../types/dashboard";
import { NONE_LABEL } from "../../utils/dashboard/dimension";
import { countTable } from "../../utils/dashboard/count";
import {
  asChart,
  asTable,
  isCountView,
  panelDimensions,
} from "../../utils/dashboard/panel";
import type {
  IDimensionPath,
  IFieldNode,
} from "../../utils/dashboard/dimensionNodes";
import { applyField, type FieldAction } from "../../utils/dashboard/fields";
import {
  andFilters,
  buildRootFilter,
  noneFilterOf,
  type ResolveDimension,
} from "../../utils/dashboard/filter";
import {
  describeError,
  type GroupByQuery,
  type IGroupByLogEntry,
} from "../../composables/useDashboardLoad";
import { movePanel, newPanelLayout } from "../../utils/dashboard/layout";
import {
  cuePlacement,
  dropTarget,
  type IDropTarget,
} from "../../utils/dashboard/drag";
import { layoutSize, snapLayout } from "../../utils/dashboard/resize";
import Button from "../Button.vue";
import InputListbox from "../input/Listbox.vue";
import Message from "../Message.vue";
import Modal from "../Modal.vue";
import TextNoResultsMessage from "../text/NoResultsMessage.vue";
import ActiveFilters from "../filter/ActiveFilters.vue";
import type { ActiveFilter } from "../../../types/filters";
import { formatFilterValue } from "../../utils/formatFilterValue";
import DashboardCountPanel from "./DashboardCountPanel.vue";
import DashboardChartPanel from "./DashboardChartPanel.vue";
import { explorerLink } from "../../utils/dashboard/explorer";
import DashboardPanelControls, {
  type PanelView,
} from "./DashboardPanelControls.vue";
import DashboardQueryLog from "./DashboardQueryLog.vue";
import DashboardPivotPanel from "./DashboardPivotPanel.vue";
import DashboardFieldsSidebar from "./DashboardFieldsSidebar.vue";

type Part = "chart" | "rows" | "columns";
type Selected = (string | null)[];

interface IDashboardPage {
  query: GroupByQuery;
  rootTables: { id: string; label: string }[];
  loadPaths: (rootTableId: string) => Promise<IDimensionPath[]>;
  loadFields: (rootTableId: string, trail: IColumn[]) => Promise<IFieldNode[]>;
  tableLink: (tableId: string, schemaId?: string) => string;
}

const BOX_CLASSES = {
  height: {
    1: "min-h-[11rem]",
    2: "row-span-2 min-h-[23rem]",
    3: "row-span-3 min-h-[35rem]",
    4: "row-span-4 min-h-[47rem]",
  },
  width: { 1: "", 2: "md:col-span-2", 3: "md:col-span-2 lg:col-span-3" },
};

const props = defineProps<IDashboardPage>();

const state = defineModel<DashboardState>({ required: true });
const root = computed(() => state.value.root);
const panels = computed({
  get: () => state.value.panels,
  set: (next: IDashboardPanel[]) => {
    state.value = { ...state.value, panels: next };
  },
});
const rootField = useTemplateRef<HTMLElement>("rootField");
const grid = useTemplateRef<HTMLElement>("grid");
const confirmButton = useTemplateRef<{ $el: HTMLElement }>("confirmButton");

const pathsByRoot = ref<Record<string, IDimensionPath[]>>({});
const rootErrors = ref<Record<string, string>>({});
const pendingRoot = ref<string | null>(null);
const clearing = ref(false);
const clearConfirm = useTemplateRef<{ $el: HTMLElement }>("clearConfirm");
const clearOpener = useTemplateRef<{ $el: HTMLElement }>("clearOpener");
const dragging = ref<string | null>(null);
const queryFor = ref<string | null>(null);
const logs = ref<Record<string, IGroupByLogEntry[]>>({});
const [DefineActions, ReuseActions] = createReusableTemplate<{
  panel: IDashboardPanel;
  ready: boolean;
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
      console.error(`The dashboard could not load ${rootTableId}`, reason);
      started.delete(rootTableId);
      rootErrors.value[rootTableId] = describeError(reason);
    });
  started.set(rootTableId, promise);
  return promise;
}

const rootPaths = computed(() =>
  root.value ? pathsByRoot.value[root.value] ?? null : null
);
const addedPaths = ref<IDimensionPath[]>([]);
const resolving = ref(0);
const tried = new Set<string>();
const knownPaths = computed(() =>
  rootPaths.value ? [...rootPaths.value, ...addedPaths.value] : null
);
const loadTrail = (trail: IColumn[]) =>
  props.loadFields(root.value ?? "", trail);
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
    ((rootPaths.value === null && !rootError.value) || resolving.value > 0)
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
  addedPaths.value = [];
});

watch([root, () => panels.value.length === 0], () => {
  pendingRoot.value = null;
  clearing.value = false;
});

function resolveColumns(dimension: IDashboardDimension): IColumn[] | null {
  const value = dimension.path.join("/");
  return (
    knownPaths.value?.find((entry) => entry.value === value)?.columns ?? null
  );
}

const resolve: ResolveDimension = (dimension) => {
  const columns = resolveColumns(dimension);
  if (!columns) {
    throw new Error(`Dimension ${dimension.path.join(" > ")} is not loaded`);
  }
  return columns;
};

type CountPanel = Extract<IDashboardPanel, { kind: "count" }>;

const countTarget = (panel: CountPanel) =>
  countTable(knownPaths.value, panel.path, root.value);

const isReady = (panel: IDashboardPanel) =>
  panel.kind === "count"
    ? countTarget(panel) !== null
    : panelDimensions(panel).every(
        (dimension) => resolveColumns(dimension) !== null
      );

const filters = computed(() => {
  const ready = panels.value.filter(isReady);
  return Object.fromEntries(
    ready.map((panel) => [
      panel.id,
      andFilters(
        buildRootFilter(ready, panel.id, resolve),
        noneFilterOf(panel, resolve)
      ),
    ])
  );
});

const explorer = computed(() =>
  explorerLink(panels.value.filter(isReady), resolve)
);

function labelOf({ path }: IDashboardDimension): string {
  const known = knownPaths.value ?? [];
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

function problemOf(panel: IDashboardPanel): string {
  if (rootError.value) {
    return `Could not load the table ${root.value}. ${rootError.value}`;
  }
  if (unknownRoot.value) {
    return `The root table ${root.value} cannot be found, so this panel cannot load.`;
  }
  const missing = panelDimensions(panel).find(
    (dimension) => resolveColumns(dimension) === null
  );
  const name = missing ? labelOf(missing) : titleOf(panel);
  return `Column ${name} cannot be found. It may be removed, lie more than three tables deep, or be hidden from you.`;
}

function replace(panel: IDashboardPanel) {
  panels.value = panels.value.map((entry) =>
    entry.id === panel.id ? panel : entry
  );
}

function remove(id: string) {
  panels.value = panels.value.filter((panel) => panel.id !== id);
}

function removePanel(id: string) {
  const at = panels.value.findIndex((panel) => panel.id === id);
  const next = panels.value[at + 1]?.id ?? panels.value[at - 1]?.id ?? null;
  remove(id);
  focusLater(
    () =>
      (next === null
        ? null
        : grid.value?.querySelector<HTMLElement>(
            `[data-panel-id="${CSS.escape(next)}"] [data-panel-menu]`
          )) ??
      rootField.value?.querySelector<HTMLElement>("#dashboard-page-root")
  );
}

function viewed(
  panel: IDashboardPanel,
  view: PanelView
): IDashboardPanel | null {
  if (panel.kind === "count") return null;
  if (view === "count") return { ...panel, view: "count" };
  if (panel.kind === "chart") {
    return view === "table" ? asTable(panel) : { ...panel, view: "chart" };
  }
  if (view === "table") {
    const { view: _was, ...table } = panel;
    return table;
  }
  return asChart(panel);
}

function setView(panel: IDashboardPanel, view: PanelView) {
  const next = viewed(panel, view);
  if (!next) return;
  const layout =
    view !== "count" && !isCountView(panel) && panel.kind !== "count"
      ? panel.layout
      : view === "chart" && next.kind === "chart"
      ? newPanelLayout("chart", resolve(next.dimension))
      : newPanelLayout(view === "table" ? "pivot" : "count", []);
  replace({ ...next, layout });
}

function setHideEmpty(panel: IDashboardPanel, on: boolean) {
  if (panel.kind !== "pivot") return;
  const { hideEmpty: _was, ...rest } = panel;
  replace(on ? { ...rest, hideEmpty: true } : rest);
}

function setSubtotals(panel: IDashboardPanel, on: boolean) {
  if (panel.kind !== "pivot") return;
  const { hideSubtotals: _was, ...rest } = panel;
  replace(on ? rest : { ...rest, hideSubtotals: true });
}

function setHideNone(panel: IDashboardPanel, hide: boolean) {
  if (panel.kind === "count") return;
  const { hideNone: _was, ...rest } = panel;
  replace(hide ? { ...rest, hideNone: true } : rest);
}

function setLog(panelId: string, entries: IGroupByLogEntry[]) {
  logs.value[panelId] = entries;
}

function measureGrid(): GridSpec | undefined {
  const element = grid.value;
  if (!element) return undefined;
  const style = getComputedStyle(element);
  const columns = style.gridTemplateColumns.split(" ").filter(Boolean);
  const columnWidth = parseFloat(columns[0] ?? "");
  const gap = parseFloat(style.columnGap);
  const rowHeight = parseFloat(style.gridAutoRows);
  return [columnWidth, gap, rowHeight].every(Number.isFinite)
    ? { columns: columns.length, columnWidth, gap, rowHeight }
    : undefined;
}

interface IResize {
  id: string;
  layout: IDashboardPanel["layout"];
  size: { width: number; height: number };
}

const resizing = ref<IResize | null>(null);
let stopResize: (() => void) | null = null;

type ResizeAxis = "both" | "width" | "height";

function startResize(
  panel: IDashboardPanel,
  event: PointerEvent,
  axis: ResizeAxis = "both"
) {
  const spec = measureGrid();
  if (!spec) return;
  stopResize?.();
  const { clientX, clientY } = event;
  const show = (layout: IDashboardPanel["layout"]) => {
    resizing.value = { id: panel.id, layout, size: layoutSize(layout, spec) };
  };
  const onMove = (move: PointerEvent) => {
    const snapped = snapLayout(
      panel.layout,
      axis === "height" ? 0 : move.clientX - clientX,
      axis === "width" ? 0 : move.clientY - clientY,
      spec
    );
    show({
      width: axis === "height" ? panel.layout.width : snapped.width,
      height: axis === "width" ? panel.layout.height : snapped.height,
    });
  };
  const finish = (commit: boolean) => {
    const layout = resizing.value?.layout;
    stopResize?.();
    if (commit && layout) {
      const current = panels.value.find((entry) => entry.id === panel.id);
      if (
        current &&
        (current.layout.width !== layout.width ||
          current.layout.height !== layout.height)
      ) {
        replace({ ...current, layout });
      }
    }
  };
  const onUp = () => finish(true);
  const onCancel = () => finish(false);
  const onKey = (key: KeyboardEvent) => {
    if (key.key === "Escape") finish(false);
  };
  window.addEventListener("pointermove", onMove);
  window.addEventListener("pointerup", onUp);
  window.addEventListener("pointercancel", onCancel);
  window.addEventListener("keydown", onKey);
  stopResize = () => {
    window.removeEventListener("pointermove", onMove);
    window.removeEventListener("pointerup", onUp);
    window.removeEventListener("pointercancel", onCancel);
    window.removeEventListener("keydown", onKey);
    resizing.value = null;
    stopResize = null;
  };
}

const landing = ref<IDropTarget | null>(null);
let stopMove: (() => void) | null = null;

function startMove(panel: IDashboardPanel, event: PointerEvent) {
  const element = grid.value;
  const spec = measureGrid();
  if (!element || !spec) return;
  stopMove?.();
  const box = element.getBoundingClientRect();
  const items = panels.value.map(({ id, layout }) => ({ id, layout }));
  const at = (x: number, y: number): IDropTarget | null =>
    dropTarget(items, panel.id, x - box.left, y - box.top, spec, {
      width: box.width,
      height: box.height,
    });
  dragging.value = panel.id;
  landing.value = at(event.clientX, event.clientY);
  const onMove = (move: PointerEvent) => {
    landing.value = at(move.clientX, move.clientY);
  };
  const finish = (commit: boolean) => {
    const target = landing.value;
    stopMove?.();
    if (commit && target) {
      const from = panels.value.findIndex((entry) => entry.id === panel.id);
      const to = target.index;
      if (from !== to) panels.value = movePanel(panels.value, panel.id, to);
    }
  };
  const onUp = (up: PointerEvent) => {
    landing.value = at(up.clientX, up.clientY);
    finish(true);
  };
  const onCancel = () => finish(false);
  const onKey = (key: KeyboardEvent) => {
    if (key.key === "Escape") finish(false);
  };
  window.addEventListener("pointermove", onMove);
  window.addEventListener("pointerup", onUp);
  window.addEventListener("pointercancel", onCancel);
  window.addEventListener("keydown", onKey);
  stopMove = () => {
    window.removeEventListener("pointermove", onMove);
    window.removeEventListener("pointerup", onUp);
    window.removeEventListener("pointercancel", onCancel);
    window.removeEventListener("keydown", onKey);
    dragging.value = null;
    landing.value = null;
    stopMove = null;
  };
}

onBeforeUnmount(() => {
  stopResize?.();
  stopMove?.();
});

function focusLater(target: () => HTMLElement | null | undefined) {
  nextTick(() => setTimeout(() => target()?.focus()));
}

async function requestRoot(option: { value: string } | null | undefined) {
  const next = option?.value;
  if (!next) return;
  if (next === root.value) return;
  if (panels.value.length === 0) {
    state.value = { root: next, panels: [], dashboard: null };
    return;
  }
  pendingRoot.value = next;
  focusLater(() => confirmButton.value?.$el);
}

function confirmRoot() {
  const next = pendingRoot.value;
  if (next !== null) {
    state.value = { root: next, panels: [], dashboard: null };
  }
  pendingRoot.value = null;
  focusLater(() =>
    rootField.value?.querySelector<HTMLElement>("#dashboard-page-root")
  );
}

function keepRoot() {
  pendingRoot.value = null;
  focusLater(() =>
    rootField.value?.querySelector<HTMLElement>("#dashboard-page-root")
  );
}

function askClear() {
  clearing.value = true;
  focusLater(() => clearConfirm.value?.$el);
}

function confirmClear() {
  panels.value = [];
  clearing.value = false;
  focusLater(() => clearOpener.value?.$el);
}

function keepPanels() {
  clearing.value = false;
  focusLater(() => clearOpener.value?.$el);
}

const clearMessage = computed(() => {
  const count = panels.value.length;
  return `Clearing the dashboard removes ${count} ${
    count === 1 ? "panel" : "panels"
  } and their selections. The root table stays.`;
});

const pendingMessage = computed(() => {
  const count = panels.value.length;
  const target =
    rootOptions.value.find((option) => option.value === pendingRoot.value)
      ?.label ?? pendingRoot.value;
  return `Changing the root table to ${target} removes ${count} ${
    count === 1 ? "panel" : "panels"
  } and their selections.`;
});

async function walk(
  path: string[],
  kind: IFieldNode["kind"]
): Promise<IDimensionPath | null> {
  let trail: IColumn[] = [];
  let found: IFieldNode | undefined;
  for (const id of path) {
    const nodes = await loadTrail(trail);
    found = nodes.find((node) => node.dimension.path.at(-1) === id);
    if (!found) return null;
    trail = found.dimension.columns;
  }
  return found?.kind === kind ? found.dimension : null;
}

async function resolveMissing() {
  const rootId = root.value;
  if (!rootPaths.value || rootId === null || unknownRoot.value) return;
  const wanted = panels.value
    .flatMap((panel): { path: string[]; kind: IFieldNode["kind"] }[] =>
      panel.kind === "count"
        ? panel.path.length && countTarget(panel) === null
          ? [{ path: panel.path, kind: "table" as const }]
          : []
        : panelDimensions(panel)
            .filter((dimension) => resolveColumns(dimension) === null)
            .map(({ path }) => ({ path, kind: "column" as const }))
    )
    .map((entry) => ({
      ...entry,
      key: `${rootId}|${entry.kind}|${entry.path.join("/")}`,
    }))
    .filter(({ key }) => !tried.has(key));
  if (wanted.length === 0) return;
  wanted.forEach(({ key }) => tried.add(key));
  resolving.value++;
  try {
    const found = await Promise.all(
      wanted.map(({ path, kind }) => walk(path, kind))
    );
    if (root.value !== rootId) return;
    const fresh = found.filter(
      (entry): entry is IDimensionPath =>
        entry !== null &&
        !knownPaths.value?.some((known) => known.value === entry.value)
    );
    if (fresh.length) addedPaths.value = [...addedPaths.value, ...fresh];
  } catch (reason) {
    console.error("The dashboard could not look up a deep column", reason);
    wanted.forEach(({ key }) => tried.delete(key));
  } finally {
    resolving.value--;
  }
}

watch([panels, rootPaths, root], resolveMissing, { immediate: true });

const dragField = ref<IFieldNode | null>(null);
type Hover = FieldAction | { to: "blocked"; panelId: string };
const dropAction = ref<Hover | null>(null);
const pointer = ref<{ x: number; y: number } | null>(null);
const motion = usePreferredReducedMotion();
const announcement = ref("");

function describeAdded(node: IFieldNode, action: FieldAction): string {
  const label = node.dimension.label;
  switch (action.to) {
    case "chart":
      return `Added a chart of ${label}`;
    case "count":
      return `Added a count tile of ${label}`;
    case "level":
      return `Added ${label} to the pivot table`;
  }
}

function addField(node: IFieldNode, action: FieldAction) {
  const { value } = node.dimension;
  if (!knownPaths.value?.some((entry) => entry.value === value)) {
    addedPaths.value = [...addedPaths.value, node.dimension];
  }
  const next = applyField(panels.value, node, action, resolve);
  if (next === panels.value) {
    announcement.value = `${node.dimension.label} cannot be added there`;
    return;
  }
  const grown = next.length > panels.value.length;
  const known = new Set(panels.value.map((panel) => panel.id));
  const added = next.find((panel) => !known.has(panel.id));
  panels.value = next;
  announcement.value = describeAdded(node, action);
  if (grown && added) nextTick(() => reveal(added.id));
}

function reveal(id: string, tries = 40) {
  const element = grid.value?.querySelector<HTMLElement>(
    `[data-panel-id="${CSS.escape(id)}"]`
  );
  const menu = element?.querySelector<HTMLElement>("[data-panel-menu]");
  if (!element || (!menu && tries > 0)) {
    if (tries > 0) setTimeout(() => reveal(id, tries - 1), 50);
    return;
  }
  element.scrollIntoView({
    behavior: motion.value === "reduce" ? "auto" : "smooth",
    block: "nearest",
  });
  menu?.focus({ preventScroll: true });
}

function refuse(node: IFieldNode) {
  announcement.value = refusal(node);
}

const refusal = (node: IFieldNode) =>
  `${node.dimension.label} is a table, so it cannot group this panel. Drop it beside the panels for a count tile, or open it in the fields list and drag one of its fields.`;

function actionFor(
  node: IFieldNode,
  panel: IDashboardPanel | null,
  edge: string | undefined
): Hover {
  const to = node.kind === "table" ? "count" : "chart";
  if (!panel) return { to };
  const inPlace = panel.kind === "pivot" && panel.view !== "count";
  if (!inPlace) return { to, before: panel.id };
  if (node.kind !== "column") return { to: "blocked", panelId: panel.id };
  if (panel.rows.length === 0 || edge === "rows") {
    return { to: "level", panelId: panel.id, edge: "rows" };
  }
  return { to: "level", panelId: panel.id, edge: "columns" };
}

function actionAt(element: Element | null): Hover | null {
  const node = dragField.value;
  if (!node) return null;
  const id = element?.closest<HTMLElement>("[data-panel-id]")?.dataset.panelId;
  return actionFor(
    node,
    panels.value.find((entry) => entry.id === id) ?? null,
    element?.closest<HTMLElement>("[data-drop-edge]")?.dataset.dropEdge
  );
}

function insertsPossible(panel: IDashboardPanel): boolean {
  const node = dragField.value;
  return !!node && "before" in actionFor(node, panel, "rows");
}

function canDropOn(panel: IDashboardPanel): boolean {
  const node = dragField.value;
  if (!node) return false;
  const action = actionFor(node, panel, "rows");
  return action.to === "level" || "before" in action;
}

function endDrag() {
  overRoom.value = false;
  pointer.value = null;
  dragField.value = null;
  dropAction.value = null;
}

useEventListener(document, "pointermove", () => {
  if (dragField.value) endDrag();
});

const overRoom = ref(false);

function onDragOver(event: DragEvent) {
  const action = actionAt(event.target as Element | null);
  overRoom.value = !!(event.target as Element | null)?.closest(
    "[data-drop-room]"
  );
  dropAction.value = action;
  pointer.value = { x: event.clientX ?? 0, y: event.clientY ?? 0 };
  if (!action) return;
  if (action.to === "blocked") {
    if (event.dataTransfer) event.dataTransfer.dropEffect = "none";
    return;
  }
  event.preventDefault();
  if (event.dataTransfer) event.dataTransfer.dropEffect = "copy";
}

function onDragEnd() {
  const action = dropAction.value;
  const node = dragField.value;
  endDrag();
  if (node && action?.to === "blocked") refuse(node);
}

function onDragLeave(event: DragEvent) {
  const inside = (event.currentTarget as Element).contains(
    event.relatedTarget as Node | null
  );
  if (!inside) dropAction.value = null;
}

function onDrop(event: DragEvent) {
  const node = dragField.value;
  const action = actionAt(event.target as Element | null);
  endDrag();
  if (!node || !action) return;
  event.preventDefault();
  if (action.to === "blocked") refuse(node);
  else addField(node, action);
}

const dropsOnPage = computed(() => {
  const action = dropAction.value;
  return (action?.to === "chart" || action?.to === "count") && !action.before;
});

function insertsAt(action: Hover | null): string | null {
  return (action?.to === "chart" || action?.to === "count") && action.before
    ? action.before
    : null;
}

const HINT = "Drop on a panel or beside the panels";

const cue = computed(() => {
  const node = dragField.value;
  const at = pointer.value;
  if (!node || !at) return null;
  const action = dropAction.value;
  const style = cuePlacement(at, {
    width: window.innerWidth,
    height: window.innerHeight,
  });
  const name = `${node.dimension.label}${
    node.kind === "table" ? " (table)" : ""
  }`;
  if (!action) return { style, name, result: HINT, warning: false };
  if (action.to === "blocked") {
    return {
      style,
      name,
      result: "A table cannot group this panel",
      warning: true,
    };
  }
  const here = "before" in action && action.before ? " here" : "";
  const result = {
    level: `Add as ${
      action.to === "level" && action.edge === "columns"
        ? "column"
        : "row level"
    }`,
    chart: "New chart",
    count: "New count tile",
  }[action.to];
  return { style, name, result: `${result}${here}`, warning: false };
});

function edgeOf(panel: IDashboardPanel) {
  const action = dropAction.value;
  return action?.to === "level" && action.panelId === panel.id
    ? action.edge
    : null;
}

function retry() {
  if (root.value) ensureRoot(root.value);
}

const queryPanel = computed(() =>
  panels.value.find((panel) => panel.id === queryFor.value)
);

function selectionsOf(
  panel: IDashboardPanel
): { part: Part; dimension: IDashboardDimension; selected: Selected }[] {
  if (panel.kind === "count" || isCountView(panel)) return [];
  if (panel.kind === "chart") {
    return [
      { part: "chart", dimension: panel.dimension, selected: panel.selected },
    ];
  }
  const [first] = panel.rows;
  return [
    ...(first
      ? [
          {
            part: "rows" as const,
            dimension: first,
            selected: panel.selected.rows,
          },
        ]
      : []),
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
  if (id === null) return NONE_LABEL;
  if (known[id] !== undefined) return known[id];
  const leaf = columns[columns.length - 1];
  if (leaf?.columnType.startsWith("BOOL")) return id === "true" ? "Yes" : "No";
  return id;
}

const activeFilters = computed<ActiveFilter[]>(() =>
  panels.value.filter(isReady).flatMap((panel) =>
    selectionsOf(panel).flatMap(({ part, dimension, selected }) => {
      if (!selected.length) return [];
      const columns = resolve(dimension);
      const known = labels.value[JSON.stringify([panel.id, part])];
      const { displayValue, values } = formatFilterValue(
        {
          operator: "equals",
          value: selected.map((id) => valueLabel(columns, id, known)),
        },
        {}
      );
      return [
        {
          columnId: JSON.stringify([panel.id, part]),
          labelParts: columns.map((column) => column.label),
          displayValue,
          values,
        },
      ];
    })
  )
);

function clearFilters() {
  panels.value = panels.value.map((panel) =>
    panel.kind === "chart"
      ? { ...panel, selected: [] }
      : panel.kind === "pivot"
      ? { ...panel, selected: { rows: [], columns: [] } }
      : panel
  );
}

function removeFilter(columnId: string) {
  const [panelId, part] = JSON.parse(columnId) as [string, Part];
  const panel = panels.value.find((entry) => entry.id === panelId);
  if (!panel || panel.kind === "count") return;
  replace(
    panel.kind === "chart"
      ? { ...panel, selected: [] }
      : { ...panel, selected: { ...panel.selected, [part]: [] } }
  );
}

function titleOf(panel: IDashboardPanel): string {
  if (panel.kind === "count") {
    return panel.path.length ? labelOf(panel) : rootLabel.value;
  }
  if (isCountView(panel)) return rootLabel.value;
  return panelDimensions(panel).map(labelOf).join(", ");
}

const rootCount = (panel: IDashboardPanel): CountPanel => ({
  id: panel.id,
  layout: panel.layout,
  kind: "count",
  path: [],
});

function hrefOf(panel: CountPanel): string {
  const target = countTarget(panel);
  return target ? props.tableLink(target.tableId, target.schemaId) : "";
}
</script>

<template>
  <div class="flex flex-col gap-4">
    <div class="flex flex-wrap items-end gap-4">
      <slot name="dashboards"></slot>
      <div ref="rootField" class="flex min-w-64 flex-col gap-2">
        <label
          for="dashboard-page-root"
          class="block font-bold text-record-value"
          >Root table</label
        >
        <InputListbox
          id="dashboard-page-root"
          :options="rootOptions"
          :modelValue="rootOption"
          placeholder="Pick a root table"
          @update:modelValue="requestRoot"
        />
      </div>
      <DashboardFieldsSidebar
        v-if="root !== null && !unknownRoot"
        :key="root ?? ''"
        :load="loadTrail"
        :rootLabel="rootLabel"
        @add="
          (node) =>
            addField(node, { to: node.kind === 'table' ? 'count' : 'chart' })
        "
        @dragStart="dragField = $event"
        @dragEnd="onDragEnd"
      />
      <Button
        ref="clearOpener"
        type="secondary"
        size="small"
        label="Clear dashboard"
        data-dashboard-clear
        :disabled="panels.length === 0"
        @click="askClear"
      />
    </div>

    <Message v-if="unknownRoot" id="dashboard-root-unknown" invalid>
      Table {{ root }} does not exist or has no counts. Pick another root table.
    </Message>

    <Modal
      v-if="pendingRoot !== null"
      id="dashboard-root-change"
      title="Change the root table?"
      size="small"
      :visible="true"
      @update:visible="!$event && keepRoot()"
    >
      <p class="p-8 text-record-value">{{ pendingMessage }}</p>
      <template #footer>
        <div class="py-4 flex justify-end gap-4">
          <Button type="text" :label="`Keep ${rootLabel}`" @click="keepRoot" />
          <Button
            ref="confirmButton"
            type="primary"
            label="Change root table"
            @click="confirmRoot"
          />
        </div>
      </template>
    </Modal>

    <Modal
      v-if="clearing"
      id="dashboard-clear"
      title="Clear the dashboard?"
      size="small"
      :visible="true"
      @update:visible="!$event && keepPanels()"
    >
      <p class="p-8 text-record-value">{{ clearMessage }}</p>
      <template #footer>
        <div class="py-4 flex justify-end gap-4">
          <Button type="text" label="Keep panels" @click="keepPanels" />
          <Button
            ref="clearConfirm"
            type="primary"
            label="Clear dashboard"
            @click="confirmClear"
          />
        </div>
      </template>
    </Modal>

    <div class="flex flex-col gap-4">
      <div
        data-drop-zone
        class="flex min-w-0 flex-1 flex-col gap-4"
        :class="
          root !== null && !unknownRoot
            ? [
                'min-h-64 rounded-alt border-2 text-record-value',
                dropsOnPage
                  ? 'border-solid border-current bg-hover'
                  : dragField
                  ? 'border-dashed border-current'
                  : 'border-transparent',
              ]
            : ''
        "
        @dragover="onDragOver"
        @dragleave="onDragLeave"
        @drop="onDrop"
      >
        <ActiveFilters
          :filters="activeFilters"
          @remove="removeFilter"
          @clearAll="clearFilters"
        />

        <TextNoResultsMessage
          v-if="panels.length === 0"
          :label="
            root === null
              ? 'Pick a root table to start.'
              : 'No panels yet. Drag a field from the fields list onto this page, or press the move icon of a field to add a chart or a count tile.'
          "
        />

        <DefineActions v-slot="{ panel, ready }">
          <DashboardPanelControls
            :panel="panel"
            :title="titleOf(panel)"
            :ready="ready"
            @move="startMove(panel, $event)"
            @view="setView(panel, $event)"
            @hideEmpty="setHideEmpty(panel, $event)"
            @subtotals="setSubtotals(panel, $event)"
            @hideNone="setHideNone(panel, $event)"
            @showQuery="queryFor = panel.id"
            @remove="removePanel(panel.id)"
          />
        </DefineActions>

        <div
          v-if="root !== null"
          ref="grid"
          data-panel-grid
          class="relative grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 grid-flow-dense auto-rows-[11rem] gap-4"
        >
          <div
            v-if="landing"
            data-drop-outline
            aria-hidden="true"
            class="pointer-events-none absolute z-20 rounded-alt border-2 border-dashed border-current bg-hover"
            :style="{
              left: `${landing.left}px`,
              top: `${landing.top}px`,
              width: `${landing.width}px`,
              height: `${landing.height}px`,
            }"
          ></div>
          <div
            v-for="panel in panels"
            :key="panel.id"
            :data-panel-id="panel.id"
            class="relative min-w-0"
            :class="[
              BOX_CLASSES.height[panel.layout.height],
              BOX_CLASSES.width[panel.layout.width],
              dragging === panel.id ? 'opacity-50' : '',
            ]"
          >
            <span
              aria-hidden="true"
              data-resize-handle
              title="Drag to resize"
              class="absolute bottom-0 right-0 z-10 flex h-6 w-6 cursor-nwse-resize touch-none items-end justify-end p-1"
              @pointerdown.prevent="startResize(panel, $event)"
            >
              <span
                aria-hidden="true"
                class="block h-3 w-3 border-b-2 border-r-2 border-current text-link"
              ></span>
            </span>
            <span
              data-resize-edge="right"
              aria-hidden="true"
              class="absolute right-0 top-0 bottom-6 z-10 w-2 cursor-ew-resize touch-none"
              @pointerdown.prevent="startResize(panel, $event, 'width')"
            ></span>
            <span
              data-resize-edge="bottom"
              aria-hidden="true"
              class="absolute bottom-0 left-0 right-6 z-10 h-2 cursor-ns-resize touch-none"
              @pointerdown.prevent="startResize(panel, $event, 'height')"
            ></span>
            <div
              v-if="insertsAt(dropAction) === panel.id"
              data-drop-insert
              aria-hidden="true"
              class="pointer-events-none absolute inset-0 z-20 rounded-alt border-2 border-current bg-hover"
            ></div>
            <div
              v-else-if="insertsPossible(panel)"
              data-drop-target
              aria-hidden="true"
              class="pointer-events-none absolute inset-0 z-20 rounded-alt border border-dashed border-current"
            ></div>
            <div
              v-if="resizing?.id === panel.id"
              data-resize-outline
              aria-hidden="true"
              class="pointer-events-none absolute left-0 top-0 z-20 rounded-alt border-2 border-dashed border-current bg-hover"
              :style="{
                width: `${resizing.size.width}px`,
                height: `${resizing.size.height}px`,
              }"
            ></div>
            <template v-if="isReady(panel)">
              <DashboardChartPanel
                v-if="panel.kind === 'chart' && !isCountView(panel)"
                :root="root"
                :rootLabel="rootLabel"
                :panel="panel"
                :filter="filters[panel.id]"
                :query="query"
                :columns="resolve(panel.dimension)"
                @update:panel="replace"
                @labels="setLabels(panel.id, 'chart', $event)"
                @log="setLog(panel.id, $event)"
              >
                <template #actions>
                  <ReuseActions :panel="panel" :ready="true" />
                </template>
              </DashboardChartPanel>
              <DashboardCountPanel
                v-else-if="panel.kind === 'count' || isCountView(panel)"
                :root="root"
                :panel="panel.kind === 'count' ? panel : rootCount(panel)"
                :filter="filters[panel.id]"
                :query="query"
                :label="titleOf(panel)"
                :href="
                  hrefOf(panel.kind === 'count' ? panel : rootCount(panel))
                "
                :explorer="explorer"
                @log="setLog(panel.id, $event)"
              >
                <template #actions>
                  <ReuseActions :panel="panel" :ready="true" />
                </template>
              </DashboardCountPanel>
              <DashboardPivotPanel
                v-else-if="panel.kind === 'pivot'"
                :root="root"
                :rootLabel="rootLabel"
                :panel="panel"
                :filter="filters[panel.id]"
                :query="query"
                :resolve="resolve"
                :dropEdge="edgeOf(panel)"
                :dropReady="canDropOn(panel)"
                @update:panel="replace"
                @labels="(part, found) => setLabels(panel.id, part, found)"
                @log="setLog(panel.id, $event)"
              >
                <template #actions>
                  <ReuseActions :panel="panel" :ready="true" />
                </template>
              </DashboardPivotPanel>
            </template>
            <section
              v-else
              class="flex h-full flex-wrap content-start items-start gap-x-4 gap-y-1 border border-theme rounded-alt p-4 bg-content text-record-value"
              :aria-label="titleOf(panel)"
            >
              <p v-if="loading" role="status" class="mr-auto">
                Loading {{ titleOf(panel) }}
              </p>
              <Message
                v-else
                :id="`dashboard-panel-${panel.id}-problem`"
                class="mr-auto"
                invalid
              >
                {{ problemOf(panel) }}
              </Message>
              <Button
                v-if="rootError"
                type="text"
                size="small"
                label="Try again"
                @click="retry"
              />
              <Button
                v-if="!loading && !rootError"
                type="secondary"
                size="small"
                label="Remove"
                :aria-label="`Remove ${titleOf(panel)}`"
                @click="remove(panel.id)"
              />
              <ReuseActions :panel="panel" :ready="false" />
            </section>
          </div>
        </div>
        <div
          v-if="root !== null && dragField"
          data-drop-room
          aria-hidden="true"
          class="mt-4 h-44 rounded-alt border-2"
          :class="
            overRoom && dropsOnPage
              ? 'border-solid border-current bg-hover'
              : 'border-dashed border-current'
          "
        ></div>
      </div>
    </div>

    <p role="status" class="sr-only">{{ announcement }}</p>

    <div
      v-if="cue"
      data-drop-cue
      aria-hidden="true"
      class="pointer-events-none fixed z-40 max-w-80 rounded-alt border-2 border-current bg-content px-2 py-1 text-body-sm shadow-md"
      :style="cue.style"
    >
      <p data-drop-cue-name class="font-bold text-record-value">
        {{ cue.name }}
      </p>
      <p
        data-drop-cue-result
        :class="cue.warning ? 'font-bold text-invalid' : 'text-record-value'"
      >
        {{ cue.result }}
      </p>
    </div>

    <Modal
      v-if="queryPanel"
      id="dashboard-panel-query"
      :title="`Query of ${titleOf(queryPanel)}`"
      size="large"
      :visible="true"
      @update:visible="!$event && (queryFor = null)"
    >
      <div class="p-8 text-record-value">
        <DashboardQueryLog
          id="dashboard-panel-query-log"
          :log="logs[queryPanel.id] ?? []"
        />
      </div>
    </Modal>
  </div>
</template>
