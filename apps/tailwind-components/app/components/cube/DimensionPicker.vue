<script setup lang="ts">
import { computed, nextTick, ref, useId, useTemplateRef, watch } from "vue";
import { useClickOutside } from "../../composables/useClickOutside";
import type {
  IDimensionNode,
  INavigationNode,
} from "../../utils/cube/dimensionNodes";
import BaseIcon from "../BaseIcon.vue";
import Button from "../Button.vue";

interface IDimensionPicker {
  nodes: IDimensionNode[];
  rootLabel?: string;
  alwaysOpen?: boolean;
}

const props = withDefaults(defineProps<IDimensionPicker>(), {
  rootLabel: "Table",
  alwaysOpen: false,
});

const emit = defineEmits<{
  select: [path: string[]];
  expand: [path: string[]];
}>();

const listId = useId();
const expanded = ref(props.alwaysOpen);
const trail = ref<string[]>([]);
const wrapper = useTemplateRef<HTMLElement>("wrapper");
const list = useTemplateRef<HTMLElement>("list");
const trigger = useTemplateRef<{ $el: HTMLElement }>("trigger");

watch(trail, () => list.value?.focus(), { flush: "post" });

useClickOutside(wrapper, () => {
  if (!props.alwaysOpen) close();
});

const tables = computed(() => {
  const found: INavigationNode[] = [];
  let nodes: IDimensionNode[] | null = props.nodes;
  for (const id of trail.value) {
    const node: IDimensionNode | undefined = nodes?.find(
      (entry) => entry.id === id
    );
    if (node?.kind !== "navigation") break;
    found.push(node);
    nodes = node.children;
  }
  return found;
});

const here = computed(() => tables.value.at(-1));
const columns = computed(() =>
  here.value ? here.value.children : props.nodes
);
const crumbs = computed(() => [
  props.rootLabel,
  ...tables.value.map((node) => node.label),
]);

function close() {
  expanded.value = false;
  trail.value = [];
}

function goTo(depth: number) {
  trail.value = trail.value.slice(0, depth);
}

function enter(node: INavigationNode) {
  trail.value = [...trail.value, node.id];
  if (node.children === null) emit("expand", trail.value);
}

function pick(node: IDimensionNode) {
  emit("select", [...trail.value, node.id]);
  if (!props.alwaysOpen) close();
}

async function escape() {
  if (props.alwaysOpen) return;
  close();
  await nextTick();
  trigger.value?.$el.focus();
}
</script>

<template>
  <div ref="wrapper">
    <Button
      v-if="!alwaysOpen"
      ref="trigger"
      type="outline"
      size="small"
      label="Pick a dimension"
      icon="caret-down"
      iconPosition="right"
      aria-haspopup="true"
      :aria-expanded="expanded"
      :aria-controls="listId"
      @click="expanded ? close() : (expanded = true)"
    />
    <div
      v-if="expanded"
      :id="listId"
      ref="list"
      role="group"
      tabindex="-1"
      :aria-label="here?.label ?? rootLabel"
      class="mt-1 max-h-64 overflow-y-auto border border-theme rounded-base bg-input text-input p-2 outline-none"
      @keydown.esc="escape"
    >
      <template v-if="trail.length">
        <nav aria-label="Path" class="mb-2">
          <ol class="flex flex-wrap items-center gap-1 list-none m-0 p-0">
            <li
              v-for="(crumb, depth) in crumbs"
              :key="depth"
              class="flex items-center gap-1"
            >
              <button
                v-if="depth < trail.length"
                type="button"
                class="text-link hover:underline focus-visible:underline"
                @click="goTo(depth)"
              >
                {{ crumb }}
              </button>
              <span v-else aria-current="location" class="font-bold">{{
                crumb
              }}</span>
              <BaseIcon
                v-if="depth < trail.length"
                name="caret-right"
                :width="12"
              />
            </li>
          </ol>
        </nav>
      </template>
      <template v-if="columns">
        <p v-if="columns.length === 0">
          No dimensions to pick here. You may not be allowed to see counts for
          this table.
        </p>
        <ul v-else class="list-none m-0 p-0">
          <li v-for="node in columns" :key="node.id" class="py-1">
            <button
              v-if="node.kind === 'navigation'"
              type="button"
              class="flex items-center gap-1 text-link hover:underline focus-visible:underline text-left"
              @click="enter(node)"
            >
              {{ node.label }}
              <BaseIcon name="caret-right" :width="16" />
            </button>
            <button
              v-else
              type="button"
              class="text-link hover:underline focus-visible:underline text-left"
              @click="pick(node)"
            >
              {{ node.label }}
            </button>
          </li>
        </ul>
      </template>
      <div v-else-if="here?.error" class="text-invalid">
        <p role="alert">{{ here.error }}</p>
        <button
          type="button"
          class="text-link hover:underline focus-visible:underline"
          @click="emit('expand', trail)"
        >
          Try again
        </button>
      </div>
      <p v-else role="status">Loading</p>
    </div>
  </div>
</template>
