<script setup lang="ts">
import { computed, ref } from "vue";
import type { ITopic } from "../../../types/variableGrid";
import { topicCheckState } from "../../utils/variableGrid/topicSelection";
import BaseIcon from "../BaseIcon.vue";
import Checkbox from "../input/Checkbox.vue";
import InfoLink from "./InfoLink.vue";

const props = defineProps<{
  id: string;
  topic: ITopic;
  topics: ITopic[];
  selected: string[];
  coveredByParent?: boolean;
}>();

const emit = defineEmits<{ toggle: [topic: string] }>();

const expanded = ref(false);
const childrenId = computed(() => `${props.id}-${props.topic.name}-children`);
const children = computed(() =>
  props.topics.filter((t) => t.parent?.name === props.topic.name)
);
const state = computed(() =>
  topicCheckState(props.selected, props.topic.name, props.topics)
);
</script>

<template>
  <li class="mt-2">
    <div class="flex items-center gap-1">
      <button
        v-if="children.length"
        type="button"
        class="flex h-6 w-6 shrink-0 items-center justify-center rounded-full text-search-filter-group-toggle hover:bg-search-filter-group-toggle focus-visible:outline focus-visible:outline-2"
        :aria-expanded="expanded"
        :aria-controls="childrenId"
        @click="expanded = !expanded"
      >
        <BaseIcon :name="expanded ? 'caret-down' : 'caret-right'" :width="20" />
        <span class="sr-only">{{ topic.name }}, show subtopics</span>
      </button>
      <span v-else class="w-6 shrink-0" />
      <label
        class="flex min-w-0 cursor-pointer items-center gap-2 text-body-sm text-search-filter-group-title"
        :class="{ 'cursor-not-allowed': coveredByParent }"
      >
        <Checkbox
          :modelValue="state === 'checked'"
          :indeterminate="state === 'indeterminate'"
          :disabled="coveredByParent"
          @update:modelValue="emit('toggle', topic.name)"
        />
        <span class="break-words">{{ topic.name }}</span>
      </label>
      <InfoLink
        v-if="topic.ontologyTermURI"
        :href="topic.ontologyTermURI"
        :label="`More about ${topic.name}`"
      />
    </div>
    <ul v-if="expanded && children.length" :id="childrenId" class="ml-6">
      <TopicTreeNode
        v-for="child in children"
        :key="child.name"
        :id="id"
        :topic="child"
        :topics="topics"
        :selected="selected"
        :coveredByParent="state === 'checked'"
        @toggle="emit('toggle', $event)"
      />
    </ul>
  </li>
</template>
