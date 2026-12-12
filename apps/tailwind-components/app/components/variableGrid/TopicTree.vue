<script setup lang="ts">
import { computed } from "vue";
import type { ITopic } from "../../../types/variableGrid";
import { toggleTopic } from "../../utils/variableGrid/topicSelection";
import TopicTreeNode from "./TopicTreeNode.vue";

const props = defineProps<{
  id: string;
  topics: ITopic[];
}>();

const selected = defineModel<string[]>({ required: true });

const roots = computed(() => {
  const names = new Set(props.topics.map((t) => t.name));
  return props.topics.filter((t) => !t.parent || !names.has(t.parent.name));
});
</script>

<template>
  <div>
    <h3
      :id="`${id}-heading`"
      class="font-sans text-body-base font-bold text-search-filter-group-title"
    >
      Topics
    </h3>
    <ul :aria-labelledby="`${id}-heading`">
      <TopicTreeNode
        v-for="topic in roots"
        :key="topic.name"
        :id="id"
        :topic="topic"
        :topics="topics"
        :selected="selected"
        @toggle="selected = toggleTopic(selected, $event, topics)"
      />
    </ul>
  </div>
</template>
