<script setup lang="ts">
import { useEventListener } from "@vueuse/core";
import {
  computed,
  nextTick,
  onMounted,
  reactive,
  ref,
  useId,
  watch,
} from "vue";
import type { IColumn } from "../../../../metadata-utils/src/types";
import { describeError } from "../../composables/useDashboardLoad";
import type { IFieldNode } from "../../utils/dashboard/dimensionNodes";
import { fieldTag } from "../../utils/dashboard/fields";
import BaseIcon from "../BaseIcon.vue";
import Button from "../Button.vue";
import ButtonText from "../button/Text.vue";
import InputCheckboxIcon from "../input/CheckboxIcon.vue";
import InputSearch from "../input/Search.vue";

type AddKind = "chart" | "pivot" | "count";

interface IFieldsTree {
  rootLabel: string;
  load: (trail: IColumn[]) => Promise<IFieldNode[]>;
  rowAction?: "add" | "select";
}

interface INodeRow {
  type: "node";
  key: string;
  node: IFieldNode;
  depth: number;
  open: boolean | null;
  size: number;
  position: number;
  label: string;
  description: string | undefined;
  tag: string | null;
}

interface IStatusRow {
  type: "status";
  key: string;
  depth: number;
  text: string;
  retry: IFieldNode | null;
}

interface IHiddenRow {
  type: "hidden";
  key: string;
  depth: number;
  count: number;
  node: IFieldNode;
}

const MENU_ITEMS: Record<IFieldNode["kind"], { to: AddKind; label: string }[]> =
  {
    column: [
      { to: "chart", label: "Chart" },
      { to: "pivot", label: "Pivot table" },
    ],
    table: [{ to: "count", label: "Count tile" }],
  };

const props = withDefaults(defineProps<IFieldsTree>(), { rowAction: "add" });
const selecting = computed(() => props.rowAction === "select");
const selection = defineModel<Set<string>>({ default: () => new Set() });
const canSelect = (row: INodeRow) =>
  selecting.value && (row.node.selectable ?? row.node.kind === "column");

function toggleSelected(row: INodeRow) {
  const next = new Set(selection.value);
  if (!next.delete(row.key)) next.add(row.key);
  selection.value = next;
}

defineExpose({ loadedNodes: () => Object.values(loaded).flat() });

const emit = defineEmits<{
  add: [node: IFieldNode, to: AddKind];
  dragStart: [node: IFieldNode];
  dragEnd: [];
}>();

const uid = useId();
const term = ref("");
const activeKey = ref("/");
const loaded = reactive<Record<string, IFieldNode[]>>({});
const failed = reactive<Record<string, string>>({});
const loading = reactive<Record<string, boolean>>({});
const expanded = reactive<Record<string, boolean>>({ "/": true });
const tree = ref<HTMLElement | null>(null);
const menu = ref<{
  node: IFieldNode;
  top: string;
  right: string;
} | null>(null);
const menuElement = ref<HTMLElement | null>(null);

const rootNode = computed<IFieldNode>(() => ({
  kind: "table",
  dimension: { value: "/", label: props.rootLabel, path: [], columns: [] },
}));

const keyOf = (node: IFieldNode) => node.dimension.value;
const labelOf = (node: IFieldNode) =>
  node.dimension.columns.at(-1)?.label ?? props.rootLabel;
const descriptionOf = (node: IFieldNode) =>
  node.dimension.columns.at(-1)?.description;

const inflight = new Map<string, Promise<void>>();

function ensure(node: IFieldNode): Promise<void> {
  const key = keyOf(node);
  if (loaded[key]) return Promise.resolve();
  const running = inflight.get(key);
  if (running) return running;
  loading[key] = true;
  delete failed[key];
  const request = props
    .load(node.dimension.columns)
    .then(
      (nodes) => {
        loaded[key] = nodes;
      },
      (reason) => {
        console.error(`The fields of ${labelOf(node)} did not load`, reason);
        failed[key] = describeError(reason);
      }
    )
    .finally(() => {
      loading[key] = false;
      inflight.delete(key);
    });
  inflight.set(key, request);
  return request;
}

const SEARCH_TABLES = 3;
const searching = ref(false);

async function loadForSearch() {
  if (searching.value) return;
  searching.value = true;
  try {
    let level = [rootNode.value];
    for (let depth = 0; depth < SEARCH_TABLES; depth++) {
      await Promise.all(level.map(ensure));
      level = level
        .flatMap((node) => loaded[keyOf(node)] ?? [])
        .filter((node) => node.kind === "table");
    }
  } finally {
    searching.value = false;
  }
}

onMounted(() => ensure(rootNode.value));

const needle = computed(() => term.value.trim().toLowerCase());

watch(needle, (next) => {
  Object.keys(revealed).forEach((key) => delete revealed[key]);
  announcement.value = "";
  if (next !== "") loadForSearch();
});

function hits(node: IFieldNode): boolean {
  return [labelOf(node), descriptionOf(node)].some((text) =>
    text?.toLowerCase().includes(needle.value)
  );
}

function reaches(node: IFieldNode): boolean {
  return hits(node) || (loaded[keyOf(node)]?.some(reaches) ?? false);
}

function isOpen(node: IFieldNode): boolean {
  const key = keyOf(node);
  return (
    !!expanded[key] ||
    (needle.value !== "" && (loaded[key]?.some(reaches) ?? false))
  );
}

const revealed = reactive<Record<string, boolean>>({});
const announcement = ref("");

function reveal(row: IHiddenRow) {
  const key = keyOf(row.node);
  revealed[key] = true;
  announcement.value = `Showing all fields of ${labelOf(row.node)}`;
  focusRow(key);
}

const rows = computed<(INodeRow | IStatusRow | IHiddenRow)[]>(() => {
  const out: (INodeRow | IStatusRow | IHiddenRow)[] = [];
  const status = (
    key: string,
    depth: number,
    text: string,
    retry: IFieldNode | null = null
  ) => out.push({ type: "status", key: `${key}#status`, depth, text, retry });
  const walk = (nodes: IFieldNode[], depth: number, everyone: boolean) => {
    const shown = everyone ? nodes : nodes.filter(reaches);
    shown.forEach((node, index) => {
      const key = keyOf(node);
      const expandable = node.kind === "table";
      const open = expandable ? isOpen(node) : null;
      out.push({
        type: "node",
        key,
        node,
        depth,
        open,
        size: shown.length,
        position: index + 1,
        label: labelOf(node),
        description: descriptionOf(node),
        tag: node.dimension.columns.at(-1)
          ? fieldTag(node.dimension.columns.at(-1)!)
          : null,
      });
      if (!open) return;
      if (loading[key]) status(key, depth + 1, "Loading");
      else if (failed[key]) status(key, depth + 1, failed[key], node);
      else if (loaded[key]?.length === 0) {
        status(key, depth + 1, "Nothing here to group on");
      } else {
        const children = loaded[key] ?? [];
        const everyone = needle.value === "" || !!revealed[key];
        walk(children, depth + 1, everyone);
        const count = everyone
          ? 0
          : children.filter((child) => !reaches(child)).length;
        if (count > 0) {
          out.push({
            type: "hidden",
            key: `${key}#hidden`,
            depth: depth + 1,
            count,
            node,
          });
        }
      }
    });
  };
  walk([rootNode.value], 0, true);
  if (
    needle.value !== "" &&
    out.filter((row) => row.type === "node").length === 1 &&
    !searching.value
  ) {
    out.push({
      type: "status",
      key: "none#status",
      depth: 1,
      text: "No field matches",
      retry: null,
    });
  }
  return out;
});

const nodeRows = computed(() =>
  rows.value.filter((row): row is INodeRow => row.type === "node")
);

const tabKey = computed(() =>
  nodeRows.value.some((row) => row.key === activeKey.value)
    ? activeKey.value
    : "/"
);

function activate(row: INodeRow) {
  activeKey.value = row.key;
  if (canSelect(row)) toggleSelected(row);
  else if (row.open !== null) toggle(row);
}

function toggle(row: INodeRow) {
  const key = row.key;
  expanded[key] = !row.open;
  if (expanded[key]) ensure(row.node);
}

async function focusRow(key: string) {
  activeKey.value = key;
  await nextTick();
  tree.value
    ?.querySelector<HTMLElement>(`[data-field-key="${CSS.escape(key)}"]`)
    ?.focus();
}

function onTreeKey(event: KeyboardEvent, row: INodeRow) {
  const list = nodeRows.value;
  const at = list.findIndex((entry) => entry.key === row.key);
  const move = (target: INodeRow | undefined) => {
    if (target) focusRow(target.key);
  };
  switch (event.key) {
    case "ArrowDown":
      move(list[at + 1]);
      break;
    case "ArrowUp":
      move(list[at - 1]);
      break;
    case "Home":
      move(list[0]);
      break;
    case "End":
      move(list.at(-1));
      break;
    case "ArrowRight":
      if (row.open === false) toggle(row);
      else if (row.open) move(list[at + 1]);
      break;
    case "ArrowLeft":
      if (row.open) toggle(row);
      else move(list.slice(0, at).findLast((entry) => entry.depth < row.depth));
      break;
    case " ":
      if (!canSelect(row)) return;
      toggleSelected(row);
      break;
    case "Enter":
      if (canSelect(row)) toggleSelected(row);
      else if (row.open !== null) toggle(row);
      else if (!selecting.value) openMenu(row.node, addButtonOf(row.key));
      break;
    default:
      return;
  }
  event.preventDefault();
}

const addButtonOf = (key: string) =>
  tree.value?.querySelector<HTMLElement>(
    `[data-field-key="${CSS.escape(key)}"] [data-field-add]`
  ) ?? null;

async function openMenu(node: IFieldNode, trigger: HTMLElement | null) {
  if (!trigger) return;
  const box = trigger.getBoundingClientRect();
  activeKey.value = keyOf(node);
  menu.value = {
    node,
    top: `${box.bottom}px`,
    right: `${window.innerWidth - box.right}px`,
  };
  await nextTick();
  menuItems()[0]?.focus();
}

const menuItems = () =>
  Array.from(
    menuElement.value?.querySelectorAll<HTMLElement>('[role="menuitem"]') ?? []
  );

function closeMenu(returnFocus: boolean) {
  const node = menu.value?.node;
  menu.value = null;
  if (returnFocus && node) addButtonOf(keyOf(node))?.focus();
}

function chooseFromMenu(to: AddKind) {
  const node = menu.value?.node;
  if (!node) return;
  closeMenu(true);
  emit("add", node, to);
}

function onMenuKey(event: KeyboardEvent) {
  const items = menuItems();
  const at = items.indexOf(document.activeElement as HTMLElement);
  if (event.key === "Escape") closeMenu(true);
  else if (event.key === "ArrowDown") items[(at + 1) % items.length]?.focus();
  else if (event.key === "ArrowUp") {
    items[(at - 1 + items.length) % items.length]?.focus();
  } else if (event.key === "Tab") closeMenu(false);
  else return;
  if (event.key !== "Tab") event.preventDefault();
}

useEventListener(document, "pointerdown", (event: PointerEvent) => {
  const target = event.target as Element | null;
  if (menu.value && !target?.closest("[data-field-menu], [data-field-add]")) {
    closeMenu(false);
  }
});

function startDrag(event: DragEvent, node: IFieldNode) {
  event.dataTransfer?.setData("text/plain", node.dimension.label);
  if (event.dataTransfer) event.dataTransfer.effectAllowed = "copy";
  emit("dragStart", node);
}
</script>

<template>
  <div class="flex flex-col gap-2 min-w-0">
    <p
      role="status"
      :class="searching && needle !== '' ? 'text-body-sm' : 'sr-only'"
    >
      {{
        searching && needle !== ""
          ? "Loading more levels to search"
          : announcement
      }}
    </p>
    <div
      data-fields-frame
      class="overflow-y-auto max-h-screen border border-theme rounded-alt bg-content text-record-value"
      @scroll="menu && closeMenu(false)"
    >
      <div
        data-fields-search
        class="sticky top-0 z-10 flex flex-col gap-1 border-b border-theme bg-content p-2"
      >
        <label :for="`${uid}-search`" class="sr-only">Search fields</label>
        <InputSearch
          :id="`${uid}-search`"
          v-model="term"
          size="small"
          placeholder="Search fields"
        />
        <p class="text-body-sm text-input-description">
          {{
            selecting
              ? "Search looks three tables deep."
              : "Drag a field onto the page, or use Add. Search looks three tables deep."
          }}
        </p>
      </div>
      <div
        ref="tree"
        role="tree"
        :aria-label="`Fields of ${rootLabel}`"
        :aria-multiselectable="selecting ? true : undefined"
      >
        <template v-for="row in rows" :key="row.key">
          <div
            v-if="row.type === 'node'"
            role="treeitem"
            :data-field-key="row.key"
            :aria-level="row.depth + 1"
            :aria-setsize="row.size"
            :aria-posinset="row.position"
            :aria-expanded="row.open ?? undefined"
            :aria-labelledby="`${uid}-label-${row.key}`"
            :aria-checked="canSelect(row) ? selection.has(row.key) : undefined"
            :aria-describedby="
              row.description ? `${uid}-description-${row.key}` : undefined
            "
            :tabindex="tabKey === row.key ? 0 : -1"
            :draggable="!selecting"
            class="group/row flex items-start gap-1 py-1 pr-1 hover:bg-hover focus:bg-hover"
            :class="
              selecting
                ? 'cursor-pointer'
                : 'cursor-grab active:cursor-grabbing'
            "
            :style="{ paddingLeft: `${row.depth + 0.25}rem` }"
            @click="activate(row)"
            @keydown.self="onTreeKey($event, row)"
            @dragstart="startDrag($event, row.node)"
            @dragend="emit('dragEnd')"
          >
            <span
              v-if="!selecting"
              data-drag-handle
              aria-hidden="true"
              class="mt-1 flex w-3 shrink-0 justify-center text-input-description"
            >
              <BaseIcon name="drag" :width="12" />
            </span>
            <span
              class="mt-1 flex w-4 shrink-0 justify-center"
              aria-hidden="true"
              @click.stop="row.open !== null && toggle(row)"
            >
              <BaseIcon
                v-if="row.open !== null"
                :name="row.open ? 'caret-down' : 'caret-right'"
                :width="16"
              />
            </span>
            <span
              v-if="selecting"
              aria-hidden="true"
              class="mt-0.5 flex w-5 shrink-0 justify-center"
            >
              <InputCheckboxIcon
                v-if="canSelect(row)"
                class="!mr-0"
                :checked="selection.has(row.key)"
              />
            </span>
            <span class="flex min-w-0 flex-1 flex-col">
              <span class="flex flex-wrap items-start gap-x-2">
                <span
                  :id="`${uid}-label-${row.key}`"
                  class="min-w-0 break-words text-heading-sm font-bold"
                  >{{ row.label }}</span
                >
                <span
                  v-if="row.tag"
                  aria-hidden="true"
                  class="shrink-0 rounded-alt border border-theme px-1 text-body-xs text-input-description"
                  >{{ row.tag }}</span
                >
              </span>
              <span
                v-if="row.description"
                :id="`${uid}-description-${row.key}`"
                :title="row.description"
                class="truncate text-body-xs text-input-description"
                >{{ row.description }}</span
              >
            </span>
            <span
              v-if="!selecting"
              class="shrink-0"
              :class="
                tabKey === row.key
                  ? 'opacity-100'
                  : 'opacity-0 group-hover/row:opacity-100 group-focus-within/row:opacity-100'
              "
            >
              <Button
                type="text"
                size="tiny"
                icon="plus"
                label="Add"
                data-field-add
                :aria-label="`Add ${row.label}`"
                aria-haspopup="menu"
                :aria-expanded="menu?.node.dimension.value === row.key"
                :tabindex="tabKey === row.key ? 0 : -1"
                @click.stop="
                  openMenu(row.node, $event.currentTarget as HTMLElement)
                "
              />
            </span>
          </div>
          <div
            v-else-if="row.type === 'hidden'"
            role="treeitem"
            data-hidden-line
            :aria-level="row.depth + 1"
            class="flex items-center gap-1 py-1 pr-1"
            :style="{ paddingLeft: `${row.depth + 1.5}rem` }"
          >
            <span class="text-body-sm italic text-input-description"
              >{{ row.count }} field{{ row.count !== 1 ? "s" : "" }} hidden by
              search</span
            >
            <ButtonText class="text-input underline" @click.stop="reveal(row)">
              (show)
            </ButtonText>
          </div>
          <div
            v-else
            role="treeitem"
            :aria-disabled="row.retry ? undefined : true"
            :aria-level="row.depth + 1"
            class="flex items-center gap-2 py-1 pr-1 text-body-sm text-input-description"
            :style="{ paddingLeft: `${row.depth + 1.5}rem` }"
          >
            <span>{{ row.text }}</span>
            <Button
              v-if="row.retry"
              type="text"
              size="tiny"
              label="Try again"
              @click="ensure(row.retry)"
            />
          </div>
        </template>
      </div>
    </div>
    <div
      v-if="menu && !selecting"
      ref="menuElement"
      role="menu"
      data-field-menu
      :aria-label="`Add ${labelOf(menu.node)}`"
      class="fixed z-30 min-w-40 bg-dropdown text-dropdown shadow-md rounded-base border py-1"
      :style="{ top: menu.top, right: menu.right }"
      @keydown="onMenuKey"
    >
      <button
        v-for="item in MENU_ITEMS[menu.node.kind]"
        :key="item.to"
        type="button"
        role="menuitem"
        class="block w-full px-4 py-2 text-left text-heading-sm hover:bg-hover focus:bg-hover"
        @click="chooseFromMenu(item.to)"
      >
        {{ item.label }}
      </button>
    </div>
  </div>
</template>
