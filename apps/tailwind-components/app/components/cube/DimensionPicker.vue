<script setup lang="ts">
import { computed, ref, useId, useTemplateRef, watch } from "vue";
import { useClickOutside } from "../../composables/useClickOutside";
import { columnTypeText } from "../../utils/cube/leaf";
import type {
  IDimensionNode,
  INavigationNode,
} from "../../utils/cube/dimensionNodes";
import BaseIcon from "../BaseIcon.vue";
import Button from "../Button.vue";
import CustomTooltip from "../CustomTooltip.vue";
import InputLabel from "../input/Label.vue";
import InputSearch from "../input/Search.vue";
import TextNoResultsMessage from "../text/NoResultsMessage.vue";

interface IDimensionPicker {
  nodes: IDimensionNode[];
  rootLabel?: string;
}

const props = withDefaults(defineProps<IDimensionPicker>(), {
  rootLabel: "Table",
});

const emit = defineEmits<{
  select: [path: string[]];
  expand: [path: string[]];
}>();

const listId = useId();
const searchId = useId();
const query = ref("");
const expanded = ref(false);
const trail = ref<string[]>([]);
const wrapper = useTemplateRef<HTMLElement>("wrapper");
const list = useTemplateRef<HTMLElement>("list");
const trigger = useTemplateRef<{ $el: HTMLElement }>("trigger");

watch(
  trail,
  () => {
    query.value = "";
    list.value?.focus();
  },
  { flush: "post" }
);

useClickOutside(wrapper, close);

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
const shown = computed(() =>
  columns.value?.filter((node) =>
    node.label.toLowerCase().includes(query.value.toLowerCase())
  )
);
const crumbs = computed(() => [
  props.rootLabel,
  ...tables.value.map((node) => node.label),
]);

function close() {
  expanded.value = false;
  query.value = "";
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
  close();
  trigger.value?.$el.focus();
}

function escape() {
  close();
  trigger.value?.$el.focus();
}
</script>

<template>
  <div ref="wrapper">
    <Button
      ref="trigger"
      type="outline"
      size="small"
      label="Pick a dimension"
      icon="caret-down"
      iconPosition="right"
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
      @keydown.esc.stop="escape"
    >
      <nav v-if="trail.length" aria-label="Path" class="mb-2">
        <ol class="flex flex-wrap items-center gap-1 list-none m-0 p-0">
          <li
            v-for="(crumb, depth) in crumbs"
            :key="depth"
            class="flex items-center gap-1"
          >
            <Button
              v-if="depth < trail.length"
              type="text"
              size="tiny"
              :label="crumb"
              @click="goTo(depth)"
            />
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
      <template v-if="columns">
        <TextNoResultsMessage
          v-if="columns.length === 0"
          label="No dimensions to pick here. You may not be allowed to see counts for this table."
        />
        <template v-else>
          <InputLabel :for="searchId" hideLabel>Search columns</InputLabel>
          <InputSearch
            :id="searchId"
            v-model="query"
            size="small"
            placeholder="Search columns"
            class="mb-2"
          />
          <TextNoResultsMessage v-if="shown?.length === 0" />
        </template>
        <ul v-if="shown?.length" class="list-none m-0 p-0">
          <li
            v-for="node in shown"
            :key="node.id"
            class="py-1 flex items-center gap-2"
          >
            <Button
              v-if="node.kind === 'navigation'"
              type="text"
              size="tiny"
              :label="node.label"
              icon="caret-right"
              iconPosition="right"
              @click="enter(node)"
            />
            <Button
              v-else
              type="text"
              size="tiny"
              :label="node.label"
              @click="pick(node)"
            />
            <span class="text-body-sm text-input-description">{{
              columnTypeText(node.columnType, node.refTableId)
            }}</span>
            <CustomTooltip
              v-if="node.description"
              label="Read more"
              hoverColor="none"
              :content="node.description"
            />
          </li>
        </ul>
      </template>
      <div v-else-if="here?.error" class="text-invalid">
        <p role="alert">{{ here.error }}</p>
        <Button
          type="text"
          size="small"
          label="Try again"
          @click="emit('expand', trail)"
        />
      </div>
      <p v-else role="status">Loading</p>
    </div>
  </div>
</template>
