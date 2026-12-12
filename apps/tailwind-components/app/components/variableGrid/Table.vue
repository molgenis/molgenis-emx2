<script setup lang="ts">
import {
  computed,
  nextTick,
  onBeforeUnmount,
  onMounted,
  onUpdated,
  ref,
  toRaw,
  useId,
  watch,
} from "vue";
import Button from "../Button.vue";
import type {
  CheckState,
  Count,
  ICountResult,
  IGridFilters,
  IGridVariable,
  IGridView,
  SelectionScope,
} from "../../../types/variableGrid";
import { cellKey, refOf, variableKey } from "../../utils/variableGrid/cellKey";
import {
  cellsInScope,
  stateOf,
  toggleKeys,
} from "../../utils/variableGrid/selection";
import {
  ROW_HEIGHT,
  scrollTopFor,
  windowOf,
} from "../../utils/variableGrid/gridWindow";
import { collapseScrollTarget } from "../../utils/variableGrid/collapseScroll";
import {
  countLabel,
  formatNumber,
  rowsByTopic,
} from "../../utils/variableGrid/topicCounts";
import {
  FRESH_TOPICS,
  searchExpanded,
  expandedTopics,
  resolveMain,
  openTopicExclusive,
  openTopicState,
  toggleTopicState,
  type ITopicOpen,
} from "../../utils/variableGrid/topicOpenState";
import { headingStack } from "../../utils/variableGrid/headingStack";
import {
  nextHeading,
  rootOf,
  topicPath,
} from "../../utils/variableGrid/topicNavigation";
import {
  clampScroll,
  revealScroll,
  wheelShift,
} from "../../utils/variableGrid/horizontalScroll";
import {
  otherGroupName,
  otherGroups,
  topicLabel,
} from "../../utils/variableGrid/otherGroups";
import {
  OTHER_TOPIC,
  setCollapseKey,
  tableRows,
  type TableRow,
} from "../../utils/variableGrid/tableRows";
import {
  visibleCollectionEvents,
  isSearching,
  visibleRows,
} from "../../utils/variableGrid/visibleRows";

const props = defineProps<{
  variables: IGridVariable[];
  filters: IGridFilters;
  counts?: ICountResult;
  loading?: boolean;
  threshold?: number;
  pageScroll?: boolean;
  stickyTop?: number;
  stickyLeft?: number;
  topicBar?: "stack";
  mainTopics?: boolean;
  manager?: boolean;
}>();
const selection = defineModel<ReadonlySet<string>>({ required: true });
const emit = defineEmits<{
  variableClick: [variable: IGridVariable];
  setClick: [set: string];
  toggleHidden: [];
  showAll: [];
  clearSearch: [];
}>();

const variableKeys = new WeakMap<IGridVariable, string>();
const NO_COUNTS: ICountResult = {
  total: { kind: "belowThreshold" },
  cells: new Map(),
};
const EVENT_COLUMN_REM = 6.5;
const focusRing =
  "focus-visible:outline focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-current";
const hintId = useId();

const chosenTopic = ref<string | null>();
const topicState = ref<ITopicOpen>(FRESH_TOPICS);
const openTopic = computed(() => {
  if (props.mainTopics) {
    return resolveMain(topicState.value, defaultMain.value, shownTopics.value);
  }
  const chosen = chosenTopic.value;
  if (chosen === null) return undefined;
  return chosen !== undefined && shownTopics.value.has(chosen)
    ? chosen
    : defaultMain.value;
});
const collapsedSets = ref<ReadonlySet<string>>(new Set());
const openedSets = ref<ReadonlySet<string>>(new Set());
const gridEl = ref<HTMLElement | null>(null);
const wrapEl = ref<HTMLElement | null>(null);
const barEl = ref<HTMLElement | null>(null);
const sx = ref(0);
const maxSx = ref(0);
const tableWidth = ref(0);

const pending = computed(() => props.counts === undefined);
const busy = computed(() => props.loading || pending.value);
const hasOther = computed(() => {
  if (props.topicBar !== "stack" || !props.mainTopics) return false;
  const known = new Set(props.filters.topicTree.map((t) => t.name));
  return rows.value.some((v) => !v.keywords?.some((k) => known.has(k.name)));
});
const otherTopicGroups = computed(() =>
  props.topicBar === "stack" && props.mainTopics
    ? otherGroups(props.filters.topicTree, props.variables)
    : []
);
const topics = computed(() => [
  ...props.filters.topicTree,
  ...otherTopicGroups.value,
  ...(hasOther.value ? [{ name: OTHER_TOPIC }] : []),
]);
const filtered = computed(() => ({ ...props.filters, counts: props.counts }));
const rows = computed(() => visibleRows(props.variables, filtered.value));
const events = computed(() =>
  visibleCollectionEvents(rows.value, filtered.value)
);
const view = computed<IGridView>(() => ({
  variables: props.variables,
  topics: topics.value,
  collectionEvents: props.filters.collectionEvents,
  visibleVariables: new Set(rows.value.map(idOf)),
  visibleCollectionEvents: new Set(events.value),
  counts: props.counts ?? NO_COUNTS,
}));
const navTopics = computed(() => {
  const used = new Set(
    rows.value.flatMap((v) => v.keywords ?? []).map((k) => k.name)
  );
  if (hasOther.value) used.add(OTHER_TOPIC);
  for (const group of otherTopicGroups.value) {
    if (topicRowsMap.value.has(group.name)) used.add(group.name);
  }
  const names = new Set(topics.value.map((t) => t.name));
  const children = new Map<string | undefined, string[]>();
  for (const t of topics.value) {
    const parent =
      t.parent && names.has(t.parent.name) ? t.parent.name : undefined;
    children.set(parent, [...(children.get(parent) ?? []), t.name]);
  }
  const out: string[] = [];
  function visit(name: string): boolean {
    const at = out.length;
    out.push(name);
    const hit = (children.get(name) ?? []).map(visit).some(Boolean);
    if (used.has(name) || hit) return true;
    out.length = at;
    return false;
  }
  (children.get(undefined) ?? []).forEach(visit);
  return out;
});
const firstTopic = computed(() => navTopics.value[0]);
const defaultMain = computed(() =>
  props.topicBar === "stack" ? undefined : firstTopic.value
);
watch(
  () => props.filters.topicTree,
  () => {
    chosenTopic.value = undefined;
    topicState.value = FRESH_TOPICS;
  }
);
const searching = computed(() => isSearching(props.filters));
const searchCollapsed = ref<ReadonlySet<string>>(new Set());
watch(
  () => [props.filters.search, props.filters.exact],
  () => (searchCollapsed.value = new Set())
);
const setMembers = computed(() => {
  const known = new Set(topics.value.map((t) => t.name));
  const members = new Map<string, IGridVariable[]>();
  for (const v of rows.value) {
    const set = v.variableSet?.name;
    if (set === undefined) continue;
    const names = (v.keywords ?? [])
      .map((k) => k.name)
      .filter((n) => known.has(n));
    const owners = names.length
      ? names.map((n) => (hasOther.value ? otherOwner(n) : n))
      : [hasOther.value ? OTHER_TOPIC : undefined];
    for (const topic of new Set(owners)) {
      const key = setCollapseKey(topic, set);
      const list = members.get(key);
      if (list) list.push(v);
      else members.set(key, [v]);
    }
  }
  return members;
});
function otherOwner(topic: string): string {
  const group = otherGroupName(topic);
  return topics.value.some((t) => t.name === group) ? group : topic;
}
const NO_TOPICS: ReadonlySet<string> = new Set();
const setCounts = computed(() => {
  const cache = new Map<string, ReadonlyMap<string, Count>>();
  const cells = props.counts?.cells;
  return (key: string): ReadonlyMap<string, Count> => {
    let result = cache.get(key);
    if (result) return result;
    const best = new Map<string, Count>();
    for (const member of setMembers.value.get(key) ?? []) {
      const own = cells?.get(idOf(member));
      for (const [event, count] of own ?? []) {
        const seen = best.get(event);
        if (count.kind === "count") {
          if (seen?.kind !== "count" || count.n > seen.n)
            best.set(event, count);
        } else if (count.kind === "belowThreshold" && seen === undefined) {
          best.set(event, count);
        }
      }
    }
    cache.set(key, best);
    result = best;
    return result;
  };
});
const topicRowsMap = computed(() => rowsByTopic(rows.value, topics.value));
const topicTotals = computed(
  () =>
    new Map([...topicRowsMap.value].map(([name, list]) => [name, list.length]))
);
const headerRows = computed(() => stackMode.value);
const shownTopics = computed(() => new Set(navTopics.value));
const expanded = computed(() => {
  if (props.mainTopics) {
    if (searching.value) {
      return searchExpanded(shownTopics.value, searchCollapsed.value);
    }
    const walked = expandedTopics(
      topicState.value,
      defaultMain.value,
      topics.value,
      shownTopics.value
    );
    if (stackMode.value || walked.size === 0) return walked;
    const main = [...walked][0]!;
    return new Set(
      topics.value
        .map((t) => t.name)
        .filter((name) => rootOf(name, topics.value) === main)
    );
  }
  const names = new Set<string>();
  let name = openTopic.value;
  while (name !== undefined && !names.has(name)) {
    names.add(name);
    name = topics.value.find((t) => t.name === name)?.parent?.name;
  }
  return names;
});
const collapsedTopics = computed(
  () =>
    new Set(
      topics.value.map((t) => t.name).filter((n) => !expanded.value.has(n))
    )
);
const body = computed(() =>
  tableRows(
    rows.value,
    topics.value,
    collapsedTopics.value,
    collapsedSets.value,
    headerRows.value,
    stackMode.value && !searching.value ? openedSets.value : undefined
  )
);
const emptyMessage = computed(() =>
  props.filters.collectionEvents.length === 0
    ? "Select at least one collection event."
    : ""
);
const foundMessage = computed(
  () =>
    `${formatNumber(rows.value.length)} ${
      rows.value.length === 1 ? "variable" : "variables"
    } found`
);
const cornerParticipants = computed(() => {
  const total = props.counts?.total;
  if (!total) return "participants loading";
  const amount =
    total.kind === "count"
      ? formatNumber(total.n)
      : `<${props.threshold ?? "threshold"}`;
  return `${amount} participants`;
});
const totalMessage = computed(() => {
  const total = props.counts?.total;
  if (!total) return "Participants: loading";
  const below = `<${props.threshold ?? "threshold"}`;
  return `Participants: ${
    total.kind === "count" ? formatNumber(total.n) : below
  }`;
});

const scopeKeys = computed(() => {
  void view.value;
  return new Map<string, string[]>();
});
function scopeId(scope: SelectionScope): string {
  return scope.kind === "row"
    ? `row:${variableKey(scope.variable)}`
    : JSON.stringify(scope);
}
function keysOf(scope: SelectionScope): string[] {
  const id = scopeId(scope);
  let keys = scopeKeys.value.get(id);
  if (!keys) {
    keys = inView(scope).map(cellKey);
    scopeKeys.value.set(id, keys);
  }
  return keys;
}
function inView(scope: SelectionScope) {
  if (scope.kind === "topic" || scope.kind === "topicEvent") {
    const variables = topicRowsMap.value.get(scope.topic) ?? [];
    const inside = { ...view.value, variables };
    return cellsInScope(
      scope.kind === "topic"
        ? { kind: "all" }
        : { kind: "column", collectionEvent: scope.collectionEvent },
      inside
    );
  }
  if (scope.kind === "setEvent" && scope.topic !== undefined) {
    const variables = topicRowsMap.value.get(scope.topic) ?? [];
    return cellsInScope(
      { ...scope, topic: undefined },
      { ...view.value, variables }
    );
  }
  return cellsInScope(scope, view.value);
}
const keySets = new WeakMap<string[], Set<string>>();
const BIG_SCOPE = 5000;
function stateIn(keys: string[]): CheckState {
  if (keys.length < BIG_SCOPE) return stateOf(selection.value, keys);
  let set = keySets.get(keys);
  if (!set) {
    set = new Set(keys);
    keySets.set(keys, set);
  }
  let selected = 0;
  for (const key of selection.value) if (set.has(key)) selected += 1;
  if (selected === 0) return "unchecked";
  return selected === keys.length ? "checked" : "indeterminate";
}
function box(scope: SelectionScope) {
  const keys = keysOf(scope);
  const state = stateIn(keys);
  return {
    modelValue: state === "checked",
    indeterminate: state === "indeterminate",
    disabled: keys.length === 0,
  };
}
const DEFER_ABOVE = 100_000;
const allBox = ref({
  modelValue: false,
  indeterminate: false,
  disabled: true,
});
let allTimer: ReturnType<typeof setTimeout> | undefined;
let allFrame = 0;
function refreshAll() {
  clearTimeout(allTimer);
  cancelAnimationFrame(allFrame);
  const big = props.variables.length * events.value.length > DEFER_ABOVE;
  if (!big || scopeKeys.value.has(scopeId({ kind: "all" }))) {
    allBox.value = box({ kind: "all" });
  } else {
    allBox.value = { ...allBox.value, disabled: true };
    allFrame = requestAnimationFrame(() => {
      allTimer = setTimeout(() => {
        allBox.value = box({ kind: "all" });
      }, 0);
    });
  }
}
watch([view, selection], refreshAll);
onBeforeUnmount(() => {
  clearTimeout(allTimer);
  cancelAnimationFrame(allFrame);
});

function headerScope(topic: string, collectionEvent?: string): SelectionScope {
  return collectionEvent === undefined
    ? { kind: "topic", topic }
    : { kind: "topicEvent", topic, collectionEvent };
}
function toggle(scope: SelectionScope) {
  selection.value = toggleKeys(selection.value, keysOf(scope));
}
function idOf(variable: IGridVariable): string {
  let id = variableKeys.get(variable);
  if (id === undefined) {
    id = variableKey(refOf(variable));
    variableKeys.set(variable, id);
  }
  return id;
}
function countsOf(variable: IGridVariable) {
  return props.counts?.cells.get(idOf(variable));
}
function maskOf(variable: IGridVariable): string {
  return events.value
    .map((e) => (selection.value.has(keyOf(variable, e)) ? "1" : "0"))
    .join("");
}
function rowBox(variable: IGridVariable) {
  const { modelValue, ...rest } = box({
    kind: "row",
    variable: refOf(variable),
  });
  return { ...rest, checked: modelValue };
}
const cellKeys = new WeakMap<IGridVariable, Map<string, string>>();
function keyOf(variable: IGridVariable, collectionEvent: string): string {
  const perEvent = cellKeys.get(variable) ?? new Map<string, string>();
  cellKeys.set(variable, perEvent);
  let key = perEvent.get(collectionEvent);
  if (key === undefined) {
    key = cellKey({ variable: refOf(variable), collectionEvent });
    perEvent.set(collectionEvent, key);
  }
  return key;
}
function toggleIn(set: ReadonlySet<string>, value: string): Set<string> {
  const next = new Set(set);
  if (!next.delete(value)) next.add(value);
  return next;
}
const busyTopic = ref<string>();
const looksOpen = (topic: string, collapsed: boolean) =>
  collapsed === (busyTopic.value === topic);
function toggleTopic(topic: string) {
  busyTopic.value = topic;
  requestAnimationFrame(() =>
    requestAnimationFrame(() => {
      applyToggle(topic);
      busyTopic.value = undefined;
    })
  );
}
async function applyToggle(topic: string) {
  const collapsing = stackMode.value && expanded.value.has(topic);
  applyToggleState(topic);
  if (!collapsing || !props.pageScroll) return;
  await nextTick();
  const row = body.value.findIndex(
    (r) => r.kind === "topic" && r.topic === topic
  );
  const target = body.value[row];
  if (target?.kind !== "topic") return;
  const y = collapseScrollTarget({
    rows: body.value.length,
    heading: row,
    depth: target.depth,
    scrollTop: currentScroll(),
    viewport: viewHeight() - offsetTop.value - headerHeight.value,
    rowHeight: ROW_HEIGHT,
  });
  if (y !== currentScroll()) scrollBodyTo(y);
}
function applyToggleState(topic: string) {
  if (props.mainTopics) {
    if (rootOf(topic, topics.value) !== topic && !stackMode.value) return;
    if (searching.value) {
      searchCollapsed.value = toggleIn(searchCollapsed.value, topic);
      return;
    }
    topicState.value = toggleTopicState(
      topicState.value,
      topic,
      expanded.value.has(topic),
      topics.value,
      navTopics.value,
      defaultMain.value,
      NO_TOPICS
    );
    return;
  }
  chosenTopic.value = openTopic.value === topic ? null : topic;
}
function toggleSet(topic: string | undefined, set: string) {
  const key = setCollapseKey(topic, set);
  if (stackMode.value && !searching.value) {
    openedSets.value = toggleIn(openedSets.value, key);
  } else collapsedSets.value = toggleIn(collapsedSets.value, key);
}
function setBox(topic: string | undefined, set: string) {
  const scope: SelectionScope = { kind: "set", set };
  const { modelValue, ...rest } = box(scope);
  return { ...rest, checked: modelValue };
}
function setMask(topic: string | undefined, set: string): string {
  return events.value
    .map((collectionEvent) => {
      const state = stateIn(
        keysOf({ kind: "setEvent", topic, set, collectionEvent })
      );
      return state === "checked" ? "1" : state === "indeterminate" ? "2" : "0";
    })
    .join("");
}
function toggleSetCell(
  topic: string | undefined,
  set: string,
  collectionEvent: string
) {
  toggle({ kind: "setEvent", topic, set, collectionEvent });
}
function toggleCell(variable: IGridVariable, collectionEvent: string) {
  toggle({
    kind: "cell",
    cell: { variable: refOf(variable), collectionEvent },
  });
}
function rowKey(row: TableRow): string {
  switch (row.kind) {
    case "topic":
      return JSON.stringify([row.kind, row.topic]);
    case "set":
      return JSON.stringify([row.kind, row.topic, row.set]);
    case "header":
      return JSON.stringify([row.kind, row.topic]);
    case "variable":
      return JSON.stringify([row.kind, row.topic, refOf(row.variable)]);
  }
}
function indent(depth: number) {
  return { paddingLeft: `${depth * 1.25}rem` };
}

const DEFAULT_VIEWPORT = 800;
const scrollTop = ref(0);
const viewport = ref(0);
const windowStart = computed(
  () =>
    windowOf(
      scrollTop.value,
      viewport.value || DEFAULT_VIEWPORT,
      body.value.length
    ).start
);
const windowEnd = computed(
  () =>
    windowOf(
      scrollTop.value,
      viewport.value || DEFAULT_VIEWPORT,
      body.value.length
    ).end
);
const windowRows = computed(() =>
  body.value.slice(windowStart.value, windowEnd.value)
);
const emptyHint = computed(
  () =>
    stackMode.value &&
    !searching.value &&
    expanded.value.size === 0 &&
    body.value.length > 0
);
const stackMode = computed(() => props.topicBar === "stack");
const offsetTop = computed(() => props.stickyTop ?? 0);
const headerHeight = ref(0);
const stack = computed(() =>
  stackMode.value ? headingStack(body.value, scrollTop.value) : []
);
const stackRows = computed(() =>
  stack.value.map((name) => ({
    name,
  }))
);
const topicIndex = computed(() => {
  const found = new Map<string, number>();
  body.value.forEach((r, i) => {
    if (r.kind === "topic") found.set(r.topic, i);
  });
  return found;
});
const pinned = computed(() => {
  if (!stackMode.value) return undefined;
  const topic = nextHeading(stack.value, navTopics.value, topics.value);
  if (topic === undefined) return undefined;
  const index = topicIndex.value.get(topic);
  const room =
    viewport.value - offsetTop.value - headerHeight.value - ROW_HEIGHT;
  const floating = !(
    index !== undefined && index * ROW_HEIGHT - scrollTop.value <= room
  );
  return { topic, floating, depth: topicPath(topic, topics.value).length - 1 };
});
async function goToTopic(name: string) {
  if (props.mainTopics && searching.value) {
    const path = new Set(topicPath(name, topics.value));
    searchCollapsed.value = new Set(
      [...searchCollapsed.value].filter((n) => !path.has(n))
    );
  } else if (props.mainTopics) {
    topicState.value = openTopicExclusive(
      topicState.value,
      name,
      topics.value,
      navTopics.value,
      defaultMain.value,
      NO_TOPICS
    );
  } else {
    chosenTopic.value = name;
  }
  await nextTick();
  await revealHeading(name);
}
async function revealHeading(name: string) {
  const index = body.value.findIndex(
    (r) => r.kind === "topic" && r.topic === name
  );
  if (index < 0 || !wrapEl.value) return;
  const target = body.value[index];
  const lift = stackMode.value && target?.kind === "topic" ? target.depth : 0;
  scrollBodyTo((index - lift) * ROW_HEIGHT);
  await nextTick();
  const heading = stackMode.value
    ? gridEl.value?.querySelector<HTMLElement>(
        `[data-stack-topic="${name}"] summary`
      )
    : undefined;
  (heading ?? cellAt(index + 1, 0))?.focus({ preventScroll: true });
}
const withoutData = computed(() => {
  if (!props.counts) return 0;
  const hiding = filtered.value.hideWithoutData;
  const other = visibleRows(props.variables, {
    ...filtered.value,
    hideWithoutData: !hiding,
  }).length;
  return Math.abs(other - rows.value.length);
});

defineExpose({ goToTopic });
function tableTop(): number {
  return gridEl.value?.getBoundingClientRect().top ?? 0;
}
function viewHeight(): number {
  return props.pageScroll
    ? window.innerHeight
    : wrapEl.value?.clientHeight ?? 0;
}
function currentScroll(): number {
  return props.pageScroll
    ? Math.max(0, -tableTop() + offsetTop.value)
    : wrapEl.value?.scrollTop ?? 0;
}
function scrollBodyTo(y: number) {
  if (props.pageScroll) {
    window.scrollTo({
      top: Math.ceil(tableTop() + window.scrollY + y - offsetTop.value) + 1,
    });
    requestAnimationFrame(() => requestAnimationFrame(onScroll));
  } else if (wrapEl.value) {
    wrapEl.value.scrollTop = y;
  }
  scrollTop.value = y;
}
function onScroll() {
  scrollTop.value = currentScroll();
  viewport.value = viewHeight();
}

function rowLength(row: number): number {
  const entry = body.value[row - 1];
  return row === 0 || entry?.kind === "variable" ? events.value.length + 1 : 1;
}
function cellAt(row: number, col: number) {
  return gridEl.value?.querySelector<HTMLElement>(
    `[data-row="${row}"][data-col="${col}"]`
  );
}
let stopRow = 0;
let stopCol = 0;
let wantedCol = 0;
function measureWidth() {
  if (!props.pageScroll) return;
  tableWidth.value = gridEl.value?.offsetWidth ?? 0;
  maxSx.value = Math.max(
    0,
    tableWidth.value - (wrapEl.value?.clientWidth ?? 0)
  );
  sx.value = clampScroll(sx.value, maxSx.value);
}
function shiftBy(dx: number) {
  sx.value = clampScroll(sx.value + dx, maxSx.value);
}
function onWheel(event: WheelEvent) {
  if (!props.pageScroll || maxSx.value === 0) return;
  const dx = wheelShift(event);
  if (dx === 0) return;
  event.preventDefault();
  shiftBy(dx);
}
function onBarScroll() {
  sx.value = clampScroll(barEl.value?.scrollLeft ?? 0, maxSx.value);
}
watch(sx, (value) => {
  if (barEl.value && barEl.value.scrollLeft !== value) {
    barEl.value.scrollLeft = value;
  }
});
let drag: { x: number; y: number; horizontal?: boolean } | undefined;
function onPointerDown(event: PointerEvent) {
  if (!props.pageScroll || event.pointerType === "mouse") return;
  drag = { x: event.clientX, y: event.clientY };
}
function onPointerMove(event: PointerEvent) {
  if (!drag) return;
  const dx = event.clientX - drag.x;
  const dy = event.clientY - drag.y;
  if (
    drag.horizontal === undefined &&
    Math.max(Math.abs(dx), Math.abs(dy)) > 8
  ) {
    drag.horizontal = Math.abs(dx) > Math.abs(dy);
  }
  if (!drag.horizontal) return;
  shiftBy(-dx);
  drag.x = event.clientX;
}
function onPointerEnd() {
  drag = undefined;
}
function revealColumn(cell: HTMLElement) {
  if (!props.pageScroll || maxSx.value === 0 || !wrapEl.value) return;
  const at = cell.getBoundingClientRect();
  const area = wrapEl.value.getBoundingClientRect();
  const sticky =
    gridEl.value?.querySelector<HTMLElement>("thead th")?.offsetWidth ?? 0;
  sx.value = clampScroll(
    revealScroll(
      { left: at.left, right: at.right },
      { left: area.left, right: area.right },
      sticky,
      sx.value
    ),
    maxSx.value
  );
}
let moving = false;
function setStop(cell: HTMLElement) {
  const old = gridEl.value?.querySelector<HTMLElement>('[tabindex="0"]');
  if (old !== cell) old?.setAttribute("tabindex", "-1");
  cell.setAttribute("tabindex", "0");
  stopRow = Number(cell.dataset.row);
  stopCol = Number(cell.dataset.col);
}
function ensureStop() {
  if (!gridEl.value || gridEl.value.querySelector('[tabindex="0"]')) return;
  const row = Math.min(stopRow, body.value.length);
  const cell =
    cellAt(row, Math.min(stopCol, rowLength(row) - 1)) ?? cellAt(0, 0);
  if (cell) setStop(cell);
}
let stickyObserver: ResizeObserver | undefined;
function syncStickyOffsets() {
  const head = gridEl.value?.querySelector<HTMLElement>("thead");
  const corner = gridEl.value?.querySelector<HTMLElement>("thead th");
  const wrap = wrapEl.value;
  if (!head || !corner || !wrap) return;
  fitToViewport();
  wrap.style.setProperty("--grid-header-height", `${head.offsetHeight}px`);
  const padded = props.pageScroll ? document.documentElement : wrap;
  padded.style.scrollPaddingTop = `${
    head.offsetHeight +
    (props.pageScroll ? offsetTop.value : 0) +
    stack.value.length * ROW_HEIGHT
  }px`;
  padded.style.scrollPaddingLeft = `${corner.offsetWidth}px`;
  viewport.value = viewHeight();
  headerHeight.value = head.offsetHeight || 0;
  measureWidth();
}
watch(() => stack.value.length, syncStickyOffsets);
const MIN_GRID_HEIGHT = 240;
function fitToViewport() {
  const wrap = wrapEl.value;
  if (!wrap) return;
  if (props.pageScroll) {
    viewport.value = window.innerHeight;
    return;
  }
  const room = window.innerHeight - wrap.getBoundingClientRect().top;
  wrap.style.maxHeight = `${Math.max(MIN_GRID_HEIGHT, Math.floor(room))}px`;
  viewport.value = wrap.clientHeight;
}
watch(gridEl, (el) => {
  stickyObserver?.disconnect();
  if (!el || typeof ResizeObserver === "undefined") return;
  stickyObserver = new ResizeObserver(syncStickyOffsets);
  const head = el.querySelector("thead");
  const corner = el.querySelector("thead th");
  if (head) stickyObserver.observe(head);
  if (corner) stickyObserver.observe(corner);
  if (wrapEl.value) stickyObserver.observe(wrapEl.value);
  stickyObserver.observe(el);
  stickyObserver.observe(document.body);
});
onBeforeUnmount(() => {
  stickyObserver?.disconnect();
  window.removeEventListener("resize", fitToViewport);
  window.removeEventListener("scroll", onScroll);
  document.documentElement.style.scrollPaddingTop = "";
  document.documentElement.style.scrollPaddingLeft = "";
});
onMounted(() => {
  window.addEventListener("resize", fitToViewport);
  if (props.pageScroll) {
    window.addEventListener("scroll", onScroll, { passive: true });
  }
  refreshAll();
  syncStickyOffsets();
  ensureStop();
});
onUpdated(ensureStop);

function positionOf(target: EventTarget | null) {
  const cell = (target as HTMLElement | null)?.closest<HTMLElement>(
    "[data-row]"
  );
  return cell
    ? { cell, row: Number(cell.dataset.row), col: Number(cell.dataset.col) }
    : undefined;
}
function onFocusin(event: FocusEvent) {
  const position = positionOf(event.target);
  if (!position) return;
  setStop(position.cell);
  if (position.col > 0) revealColumn(position.cell);
  if (!moving) wantedCol = position.col;
}
function pageSize(cell: HTMLElement): number {
  const head = gridEl.value?.querySelector<HTMLElement>("thead");
  const rowHeight = cell.closest("tr")?.offsetHeight || ROW_HEIGHT;
  const room = viewHeight() - (head?.offsetHeight ?? 0);
  return Math.max(1, Math.floor(room / rowHeight));
}
async function reveal(row: number) {
  if (!wrapEl.value || row < 1) return;
  const head = gridEl.value?.querySelector<HTMLElement>("thead");
  scrollBodyTo(
    scrollTopFor(
      row - 1,
      currentScroll(),
      viewHeight() || DEFAULT_VIEWPORT,
      head?.offsetHeight ?? 0
    )
  );
  await nextTick();
}
async function onKeydown(event: KeyboardEvent) {
  const from = positionOf(event.target);
  if (!from) return;
  const lastRow = body.value.length;
  let { row, col } = from;
  let vertical = false;
  switch (event.key) {
    case "ArrowRight":
      col += 1;
      break;
    case "ArrowLeft":
      col -= 1;
      break;
    case "ArrowDown":
      row += 1;
      vertical = true;
      break;
    case "ArrowUp":
      row -= 1;
      vertical = true;
      break;
    case "PageDown":
      row += pageSize(from.cell);
      vertical = true;
      break;
    case "PageUp":
      row -= pageSize(from.cell);
      vertical = true;
      break;
    case "Home":
      col = 0;
      if (event.ctrlKey) row = 0;
      break;
    case "End":
      col = rowLength(row) - 1;
      if (event.ctrlKey) {
        row = lastRow;
        col = rowLength(row) - 1;
      }
      break;
    default:
      return;
  }
  event.preventDefault();
  row = Math.max(0, Math.min(row, lastRow));
  col = Math.max(0, Math.min(vertical ? wantedCol : col, rowLength(row) - 1));
  if (!vertical) wantedCol = col;
  let target = cellAt(row, col);
  if (!target) {
    await reveal(row);
    target = cellAt(row, col);
  }
  if (!target) return;
  setStop(target);
  moving = true;
  target.focus({ preventScroll: true });
  target.scrollIntoView?.({ block: "nearest", inline: "nearest" });
  moving = false;
}
function eventTotal(event: string): string {
  if (!props.counts) return "";
  const total = props.counts.events?.get(event);
  if (total === undefined) return "0";
  return total.kind === "count"
    ? formatNumber(total.n)
    : `<${props.threshold ?? ""}`;
}
function eventTotalLabel(event: string): string {
  const total = props.counts?.events?.get(event);
  const amount =
    total?.kind === "belowThreshold"
      ? `fewer than ${props.threshold ?? ""}`
      : formatNumber(total?.n ?? 0);
  return `${amount} participants in ${event}`;
}
const columnCount = (event: string) =>
  keysOf({ kind: "column", collectionEvent: event }).length;
</script>

<template>
  <div>
    <p v-if="emptyMessage" class="p-4 text-title-contrast">
      {{ emptyMessage }}
    </p>
    <p v-else :id="hintId" class="sr-only">
      Arrow keys move, Space selects, Enter opens or expands, Shift and Enter
      show the details of a variable set.
    </p>
    <div
      v-if="!emptyMessage"
      ref="wrapEl"
      class="rounded-b-base rounded-t-base border border-theme"
      :class="
        pageScroll
          ? 'touch-pan-y touch-pinch-zoom overflow-x-clip'
          : 'overflow-auto'
      "
      :style="{
        '--grid-sticky-top': `${offsetTop}px`,
        '--grid-sticky-left': `${stickyLeft ?? 0}px`,
        '--grid-shift': `${pageScroll ? sx : 0}px`,
        '--grid-max': `${pageScroll ? maxSx : 0}px`,
        '--grid-bar': `${pageScroll && maxSx > 0 ? 16 : 0}px`,
      }"
      @scroll.passive="onScroll"
      @wheel="onWheel"
      @pointerdown="onPointerDown"
      @pointermove="onPointerMove"
      @pointerup="onPointerEnd"
      @pointercancel="onPointerEnd"
    >
      <table
        ref="gridEl"
        role="grid"
        aria-multiselectable="true"
        :aria-rowcount="body.length + 1"
        aria-label="Variables by collection event"
        :aria-busy="busy"
        :aria-describedby="hintId"
        class="table-fixed border-separate border-spacing-0 bg-table text-table-row [--grid-names:14rem] lg:[--grid-names:16rem]"
        :style="{
          width: '100%',
          minWidth: `calc(var(--grid-names) + ${
            events.length * EVENT_COLUMN_REM
          }rem)`,
          ...(pageScroll && {
            transform: 'translateX(calc(-1 * var(--grid-shift, 0px)))',
          }),
        }"
        @keydown="onKeydown"
        @focusin="onFocusin"
      >
        <colgroup>
          <col style="width: var(--grid-names)" />
          <col
            v-for="event in events"
            :key="event"
            :style="{ width: `${EVENT_COLUMN_REM}rem` }"
          />
          <col />
        </colgroup>
        <thead>
          <tr role="row" aria-rowindex="1">
            <th
              role="columnheader"
              data-row="0"
              data-col="0"
              tabindex="-1"
              class="sticky left-[var(--grid-sticky-left,0px)] [translate:var(--grid-shift,0px)] top-[var(--grid-sticky-top,0px)] z-20 w-56 min-w-56 max-w-56 after:absolute after:inset-x-0 after:bottom-0 after:border-b after:border-theme after:pointer-events-none shadow-[inset_-1px_0_0_var(--border-color-theme)] bg-table px-2 text-left text-table-column-header lg:w-64 lg:min-w-64 lg:max-w-64"
              :class="[stackMode ? 'py-1' : 'pb-8 pt-1', focusRing]"
              @keydown.space.exact.self.prevent="
                !stackMode && toggle({ kind: 'all' })
              "
            >
              <span v-if="stackMode" class="flex items-start gap-2">
                <InputCheckbox
                  v-if="manager"
                  tabindex="-1"
                  aria-label="Select all"
                  title="Select all"
                  v-bind="allBox"
                  @update:model-value="toggle({ kind: 'all' })"
                />
                <span v-else class="h-5 w-5 shrink-0" aria-hidden="true"></span>
                <span class="flex flex-col text-body-xs leading-tight">
                  <span class="whitespace-nowrap">
                    Collection events
                    <span aria-hidden="true">→</span>
                  </span>
                  <span class="whitespace-nowrap">{{
                    cornerParticipants
                  }}</span>
                  <span class="whitespace-nowrap">
                    Variables ({{ formatNumber(rows.length) }})
                    <span aria-hidden="true">↓</span>
                  </span>
                </span>
              </span>
              <span v-else class="inline-flex items-center gap-2">
                <InputCheckbox
                  tabindex="-1"
                  aria-label="Select all"
                  v-bind="allBox"
                  @update:model-value="toggle({ kind: 'all' })"
                />
                Select all
              </span>
            </th>
            <th
              v-for="(event, index) in events"
              :key="event"
              role="columnheader"
              data-row="0"
              :data-col="index + 1"
              tabindex="-1"
              class="sticky top-[var(--grid-sticky-top,0px)] z-10 after:absolute after:inset-x-0 after:bottom-0 after:border-b after:border-theme after:pointer-events-none bg-table px-2 text-left text-table-column-header"
              :class="[stackMode ? 'py-1' : 'pb-8 pt-1', focusRing]"
              @keydown.space.exact.self.prevent="
                (!stackMode || manager) &&
                  toggle({ kind: 'column', collectionEvent: event })
              "
            >
              <span class="inline-flex flex-col items-start gap-2">
                <InputCheckbox
                  v-if="!stackMode || manager"
                  tabindex="-1"
                  :aria-label="`Select ${event} (${columnCount(event)} cells)`"
                  v-bind="box({ kind: 'column', collectionEvent: event })"
                  @update:model-value="
                    toggle({ kind: 'column', collectionEvent: event })
                  "
                />
                <span v-else class="h-5 w-5 shrink-0" aria-hidden="true"></span>
                <span
                  class="whitespace-nowrap [writing-mode:vertical-rl] rotate-180"
                >
                  {{ event }}
                </span>
                <span
                  v-if="eventTotal(event)"
                  class="text-body-sm"
                  :title="eventTotalLabel(event)"
                >
                  <span aria-hidden="true">{{ eventTotal(event) }}</span>
                  <span class="sr-only">{{ eventTotalLabel(event) }}</span>
                </span>
              </span>
            </th>
            <th
              role="presentation"
              aria-hidden="true"
              class="sticky top-[var(--grid-sticky-top,0px)] z-10 after:absolute after:inset-x-0 after:bottom-0 after:border-b after:border-theme after:pointer-events-none bg-table p-0"
            ></th>
          </tr>
        </thead>
        <tbody>
          <tr v-if="stackMode" data-grid-stack role="presentation" class="h-0">
            <th
              role="presentation"
              :colspan="events.length + 2"
              class="sticky z-30 h-0 border-0 p-0"
              :style="{
                top: 'calc(var(--grid-sticky-top, 0px) + var(--grid-header-height, 0px))',
              }"
            >
              <div class="absolute left-0 top-0 w-full">
                <div
                  v-for="(entry, depth) in stackRows"
                  :key="entry.name"
                  :data-stack-topic="entry.name"
                  class="flex h-12 items-center border-b border-theme bg-content px-2 text-left font-bold text-title-contrast"
                >
                  <span
                    class="sticky left-[var(--grid-sticky-left,0px)] [translate:var(--grid-shift,0px)] inline-flex items-center gap-2"
                    :style="indent(depth)"
                  >
                    <button
                      type="button"
                      class="flex items-center gap-2"
                      :class="focusRing"
                      :aria-label="`${
                        expanded.has(entry.name) ? 'Collapse' : 'Expand'
                      } ${topicLabel(entry.name)}`"
                      :aria-expanded="expanded.has(entry.name)"
                      @click="toggleTopic(entry.name)"
                    >
                      <BaseIcon
                        :name="
                          expanded.has(entry.name)
                            ? 'caret-down'
                            : 'caret-right'
                        "
                        :width="16"
                        aria-hidden="true"
                      />
                      <span class="-ml-1">{{ topicLabel(entry.name) }}</span>
                    </button>
                    <span class="text-body-sm font-normal">
                      · {{ countLabel(topicTotals.get(entry.name) ?? 0) }}
                    </span>
                    <span
                      v-if="emptyHint && depth === 0"
                      class="text-body-sm font-normal text-table-row opacity-70 max-sm:hidden"
                    >
                      Open a topic to see its variables
                    </span>
                    <InputCheckbox
                      v-if="!headerRows"
                      tabindex="-1"
                      :aria-label="`Select topic ${topicLabel(entry.name)}`"
                      v-bind="box({ kind: 'topic', topic: entry.name })"
                      @update:model-value="
                        toggle({ kind: 'topic', topic: entry.name })
                      "
                    />
                  </span>
                  <span
                    v-if="depth === 0"
                    class="ml-auto bg-content px-2 text-body-sm font-normal"
                    :class="
                      pageScroll
                        ? '[translate:calc(var(--grid-shift,0px)-var(--grid-max,0px))]'
                        : 'sticky right-0'
                    "
                  >
                    <slot name="headingEnd" />
                  </span>
                </div>
              </div>
            </th>
          </tr>
          <tr v-if="windowStart > 0" aria-hidden="true">
            <td
              :colspan="events.length + 2"
              class="p-0"
              :style="{ height: `${windowStart * ROW_HEIGHT}px` }"
            ></td>
          </tr>
          <template v-for="(row, offset) in windowRows" :key="rowKey(row)">
            <tr
              v-if="row.kind === 'topic' || row.kind === 'header'"
              role="row"
              :aria-rowindex="windowStart + offset + 2"
              :style="{ height: `${ROW_HEIGHT}px` }"
            >
              <th
                v-if="row.kind === 'topic'"
                role="rowheader"
                scope="row"
                :colspan="events.length + 2"
                :data-row="windowStart + offset + 1"
                data-col="0"
                tabindex="-1"
                :aria-expanded="looksOpen(row.topic, row.collapsed)"
                :aria-busy="busyTopic === row.topic || undefined"
                class="h-12 relative after:absolute after:inset-x-0 after:bottom-0 after:border-b after:border-theme after:pointer-events-none bg-content px-2 py-0 text-left font-bold text-title-contrast"
                :class="focusRing"
                @keydown.enter.self.prevent="toggleTopic(row.topic)"
                @keydown.space.exact.self.prevent="
                  toggle({ kind: 'topic', topic: row.topic })
                "
              >
                <span
                  class="sticky left-[var(--grid-sticky-left,0px)] [translate:var(--grid-shift,0px)] inline-flex items-center gap-2"
                  :style="indent(row.depth)"
                >
                  <button
                    type="button"
                    tabindex="-1"
                    class="flex items-center gap-1 text-left"
                    :aria-expanded="looksOpen(row.topic, row.collapsed)"
                    :aria-busy="busyTopic === row.topic || undefined"
                    :class="{ 'animate-pulse': busyTopic === row.topic }"
                    @click="toggleTopic(row.topic)"
                  >
                    <BaseIcon
                      :name="
                        looksOpen(row.topic, row.collapsed)
                          ? 'caret-down'
                          : 'caret-right'
                      "
                      :width="16"
                      aria-hidden="true"
                    />
                    {{ topicLabel(row.topic) }}
                  </button>
                  <span class="text-body-sm font-normal">
                    · {{ countLabel(topicTotals.get(row.topic) ?? 0) }}
                  </span>
                  <InputCheckbox
                    v-if="!headerRows"
                    tabindex="-1"
                    :aria-label="`Select topic ${topicLabel(row.topic)}`"
                    v-bind="box({ kind: 'topic', topic: row.topic })"
                    @update:model-value="
                      toggle({ kind: 'topic', topic: row.topic })
                    "
                  />
                </span>
              </th>
              <template v-else-if="row.kind === 'header'">
                <th
                  role="rowheader"
                  scope="row"
                  :data-row="windowStart + offset + 1"
                  data-col="0"
                  tabindex="-1"
                  class="sticky left-[var(--grid-sticky-left,0px)] [translate:var(--grid-shift,0px)] z-10 h-12 w-56 min-w-56 max-w-56 after:absolute after:inset-x-0 after:bottom-0 after:border-b after:border-theme after:pointer-events-none shadow-[inset_-1px_0_0_var(--border-color-theme)] bg-table px-2 py-0 text-left font-normal lg:w-64 lg:min-w-64 lg:max-w-64"
                  :class="focusRing"
                  @keydown.space.exact.self.prevent="
                    toggle(headerScope(row.topic))
                  "
                >
                  <span class="inline-flex items-center gap-2">
                    <InputCheckbox
                      tabindex="-1"
                      :aria-label="`Select all variables in ${topicLabel(
                        row.topic
                      )}`"
                      v-bind="box(headerScope(row.topic))"
                      @update:model-value="toggle(headerScope(row.topic))"
                    />
                    <span class="text-body-sm leading-tight"> Select all </span>
                  </span>
                </th>
                <th
                  v-for="event in events"
                  :key="event"
                  scope="col"
                  class="h-12 relative after:absolute after:inset-x-0 after:bottom-0 after:border-b after:border-theme after:pointer-events-none bg-table px-2 py-0 font-normal text-table-column-header"
                >
                  <span class="flex flex-col items-start gap-1">
                    <InputCheckbox
                      tabindex="-1"
                      :aria-label="`Select ${event} in ${topicLabel(
                        row.topic
                      )}`"
                      v-bind="box(headerScope(row.topic, event))"
                      @update:model-value="
                        toggle(headerScope(row.topic, event))
                      "
                    />
                    <span
                      class="block max-w-10 truncate text-body-xs"
                      :title="event"
                    >
                      {{ event }}
                    </span>
                  </span>
                </th>
                <th
                  role="presentation"
                  aria-hidden="true"
                  class="h-12 relative after:absolute after:inset-x-0 after:bottom-0 after:border-b after:border-theme after:pointer-events-none bg-table p-0"
                ></th>
              </template>
            </tr>
            <VariableGridTableBodyRow
              v-else-if="row.kind === 'set'"
              :set="{
                name: row.set,
                size:
                  setMembers.get(setCollapseKey(row.topic, row.set))?.length ??
                  0,
                collapsed: row.collapsed,
              }"
              :depth="stackMode ? 0 : row.depth"
              :row-index="windowStart + offset + 1"
              :events="events"
              :counts="setCounts(setCollapseKey(row.topic, row.set))"
              :pending="pending"
              :threshold="threshold"
              :mask="setMask(row.topic, row.set)"
              v-bind="setBox(row.topic, row.set)"
              @toggle-set="toggleSet(row.topic, row.set)"
              @set-click="emit('setClick', row.set)"
              @toggle-cell="toggleSetCell(row.topic, row.set, $event)"
              @toggle-row="toggle({ kind: 'set', set: row.set })"
            />
            <VariableGridTableBodyRow
              v-else
              :variable="row.variable"
              :depth="
                stackMode ? (row.variable.variableSet ? 1 : 0) : row.depth
              "
              :row-index="windowStart + offset + 1"
              :events="events"
              :counts="countsOf(row.variable)"
              :pending="pending"
              :threshold="threshold"
              :mask="maskOf(row.variable)"
              v-bind="rowBox(row.variable)"
              @variable-click="emit('variableClick', row.variable)"
              @toggle-cell="toggleCell(row.variable, $event)"
              @toggle-row="
                toggle({ kind: 'row', variable: refOf(row.variable) })
              "
            />
          </template>
          <tr v-if="windowEnd < body.length" aria-hidden="true">
            <td
              :colspan="events.length + 2"
              class="p-0"
              :style="{ height: `${(body.length - windowEnd) * ROW_HEIGHT}px` }"
            ></td>
          </tr>
          <tr
            v-if="pinned"
            data-grid-pin
            :data-pin-topic="pinned.topic"
            :data-pin-floating="pinned.floating"
            role="presentation"
            class="h-0"
          >
            <th
              v-if="pinned.floating"
              role="presentation"
              :colspan="events.length + 2"
              class="sticky bottom-[var(--grid-bar,0px)] z-30 h-0 border-0 p-0"
            >
              <div class="absolute bottom-0 left-0 w-full">
                <div
                  class="flex h-12 items-center border-y border-theme bg-content px-2 text-left font-bold text-title-contrast"
                >
                  <span
                    class="sticky left-[var(--grid-sticky-left,0px)] [translate:var(--grid-shift,0px)] inline-flex items-center gap-2"
                    :style="indent(pinned.depth)"
                  >
                    <BaseIcon
                      name="caret-right"
                      :width="16"
                      aria-hidden="true"
                    />
                    <button
                      type="button"
                      class="text-left font-bold"
                      :class="focusRing"
                      @click="goToTopic(pinned.topic)"
                    >
                      {{ topicLabel(pinned.topic) }}
                    </button>
                    <span class="text-body-sm font-normal">
                      · {{ countLabel(topicTotals.get(pinned.topic) ?? 0) }}
                    </span>
                  </span>
                </div>
              </div>
            </th>
          </tr>
        </tbody>
      </table>
      <div
        v-if="pageScroll"
        v-show="maxSx > 0"
        ref="barEl"
        data-grid-scrollbar
        aria-hidden="true"
        tabindex="-1"
        class="sticky bottom-0 z-40 h-4 overflow-x-scroll overflow-y-hidden bg-content"
        @scroll.passive="onBarScroll"
      >
        <div :style="{ width: `${tableWidth}px`, height: '1px' }"></div>
      </div>
    </div>
    <p
      class="mt-2 flex flex-wrap items-baseline gap-x-3 text-body-sm text-title-contrast"
      role="status"
    >
      <span>{{ foundMessage }}</span>
      <span>{{ totalMessage }}</span>
      <span v-if="loading">Updating counts</span>
      <span v-if="searching">
        Search "{{ filters.search.trim() }}"
        <button
          type="button"
          class="text-link underline hover:text-link-hover"
          @click="emit('clearSearch')"
        >
          (clear)
        </button>
      </span>
      <span v-if="filters.selectedOnly">
        Selected only
        <button
          type="button"
          class="text-link underline hover:text-link-hover"
          @click="emit('showAll')"
        >
          (show all)
        </button>
      </span>
      <span v-if="withoutData > 0">
        {{ formatNumber(withoutData) }} without data
        {{ filters.hideWithoutData ? "hidden" : "shown" }}
        <button
          type="button"
          class="text-link underline hover:text-link-hover"
          @click="emit('toggleHidden')"
        >
          ({{ filters.hideWithoutData ? "show" : "hide" }})
        </button>
      </span>
      <span v-if="threshold !== undefined" class="opacity-70">
        &lt;{{ threshold }} fewer than {{ threshold }} participants · 0 no data
      </span>
      <slot name="status" />
    </p>
  </div>
</template>
