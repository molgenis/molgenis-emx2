<script setup lang="ts">
import { ref } from "vue";
import type { ITopic } from "../../../types/variableGrid";
import { topicsToTreeNodes } from "../../utils/variableGrid/topicNodes";
import Tree from "../../components/input/Tree.vue";

const selected = ref<string[]>(["Smoking"]);

const topics: ITopic[] = [
  {
    name: "Lifestyle",
    ontologyTermURI: "https://example.org/topics/lifestyle",
  },
  { name: "Diet", parent: { name: "Lifestyle" } },
  {
    name: "Fruit",
    parent: { name: "Diet" },
    ontologyTermURI: "https://example.org/topics/fruit",
  },
  { name: "Smoking", parent: { name: "Lifestyle" } },
  { name: "Body measures" },
];
</script>

<template>
  <div class="flex gap-6 bg-sidebar-gradient p-5">
    <Tree
      id="story-topic-tree"
      v-model="selected"
      :nodes="topicsToTreeNodes(topics)"
      :emitSelectedChildren="false"
      :searchable="false"
    />
    <pre class="text-title">{{ selected }}</pre>
  </div>
</template>
