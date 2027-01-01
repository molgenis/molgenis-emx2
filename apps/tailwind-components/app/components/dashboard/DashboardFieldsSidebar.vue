<script setup lang="ts">
import { useEventListener } from "@vueuse/core";
import { computed, nextTick, onMounted, reactive, ref, useId } from "vue";
import type { IColumn } from "../../../../metadata-utils/src/types";
import { describeError } from "../../composables/useDashboardLoad";
import type { IFieldNode } from "../../utils/dashboard/dimensionNodes";
import { fieldTag } from "../../utils/dashboard/fields";
import BaseIcon from "../BaseIcon.vue";
import Button from "../Button.vue";
import InputSearch from "../input/Search.vue";

type AddKind = "chart" | "pivot" | "count";

interface IFieldsSidebar {
  rootLabel: string;
  load: (trail: IColumn[]) => Promise<IFieldNode[]>;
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

const MENU_ITEMS: Record<IFieldNode["kind"], { to: AddKind; label: string }[]> =
  {
    column: [
      { to: "chart", label: "Chart" },
      { to: "pivot", label: "Pivot table" },
    ],
    table: [{ to: "count", label: "Count tile" }],
  };

const props = defineProps<IFieldsSidebar>();

const emit = defineEmits<{
  add: [node: IFieldNode, to: AddKind];
  dragStart: [node: IFieldNode];
  dragEnd: [];
}>();

const uid = useId();
const open = ref(true);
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

async function ensure(node: IFieldNode) {
  const key = keyOf(node);
  if (loaded[key] || loading[key]) return;
  loading[key] = true;
  delete failed[key];
  try {
    loaded[key] = await props.load(node.dimension.columns);
  } catch (reason) {
    console.error(`The fields of ${labelOf(node)} did not load`, reason);
    failed[key] = describeError(reason);
  } finally {
    loading[key] = false;
  }
}

onMounted(() => ensure(rootNode.value));

const needle = computed(() => term.value.trim().toLowerCase());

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

const rows = computed<(INodeRow | IStatusRow)[]>(() => {
  const out: (INodeRow | IStatusRow)[] = [];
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
      } else walk(loaded[key] ?? [], depth + 1, needle.value === "");
    });
  };
  walk([rootNode.value], 0, true);
  if (needle.value !== "" && out.length === 1) {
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
    case "Enter":
      if (row.open === null) openMenu(row.node, addButtonOf(row.key));
      else toggle(row);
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
  <aside
    aria-label="Fields"
    class="flex flex-col gap-2 min-w-0 lg:shrink-0"
    :class="open ? 'lg:w-80' : ''"
  >
    <div class="flex items-center gap-2">
      <h2 v-show="open" class="flex-1 font-bold text-record-heading">Fields</h2>
      <Button
        type="text"
        size="small"
        iconOnly
        :icon="open ? 'double-arrow-left' : 'double-arrow-right'"
        :label="open ? 'Hide fields' : 'Show fields'"
        :aria-expanded="open"
        aria-controls="dashboard-fields-panel"
        @click="open = !open"
      />
    </div>
    <div
      v-show="open"
      id="dashboard-fields-panel"
      class="flex flex-col gap-2 min-w-0"
    >
      <label :for="`${uid}-search`" class="sr-only">Search fields</label>
      <InputSearch
        :id="`${uid}-search`"
        v-model="term"
        size="small"
        placeholder="Search fields"
      />
      <p class="text-body-sm text-input-description">
        Searches the levels you have opened. Drag a field onto the page, or use
        Add.
      </p>
      <div
        ref="tree"
        role="tree"
        :aria-label="`Fields of ${rootLabel}`"
        class="max-h-screen overflow-y-auto border border-theme rounded-alt bg-content text-record-value"
        @scroll="menu && closeMenu(false)"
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
            :aria-describedby="
              row.description ? `${uid}-description-${row.key}` : undefined
            "
            :tabindex="tabKey === row.key ? 0 : -1"
            draggable="true"
            class="group/row flex items-start gap-1 py-1 pr-1 cursor-pointer hover:bg-hover focus:bg-hover"
            :style="{ paddingLeft: `${row.depth + 0.25}rem` }"
            @click="
              activeKey = row.key;
              row.open !== null && toggle(row);
            "
            @keydown.self="onTreeKey($event, row)"
            @dragstart="startDrag($event, row.node)"
            @dragend="emit('dragEnd')"
          >
            <span
              class="mt-1 flex w-4 shrink-0 justify-center"
              aria-hidden="true"
            >
              <BaseIcon
                v-if="row.open !== null"
                :name="row.open ? 'caret-down' : 'caret-right'"
                :width="16"
              />
            </span>
            <span class="flex min-w-0 flex-1 flex-col">
              <span class="flex items-center gap-2">
                <span
                  :id="`${uid}-label-${row.key}`"
                  class="truncate text-heading-sm font-bold"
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
            v-else
            role="treeitem"
            aria-disabled="true"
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
      v-if="menu"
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
  </aside>
</template>
