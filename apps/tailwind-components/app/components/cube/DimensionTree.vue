<script setup lang="ts">
import { ref } from "vue";
import type { IDimensionNode } from "../../utils/cube/dimensionNodes";

interface IDimensionTree {
  nodes: IDimensionNode[];
  parentPath?: string[];
}

const props = withDefaults(defineProps<IDimensionTree>(), {
  parentPath: () => [],
});

const emit = defineEmits<{
  select: [path: string[]];
  expand: [path: string[]];
}>();

const open = ref<string[]>([]);

function pathOf(node: IDimensionNode): string[] {
  return [...props.parentPath, node.id];
}

function toggle(node: IDimensionNode) {
  if (open.value.includes(node.id)) {
    open.value = open.value.filter((id) => id !== node.id);
    return;
  }
  open.value = [...open.value, node.id];
  if (node.kind === "navigation" && node.children === null) {
    emit("expand", pathOf(node));
  }
}
</script>

<template>
  <ul class="list-none m-0 p-0">
    <li v-for="node in nodes" :key="node.id" class="py-1">
      <template v-if="node.kind === 'navigation'">
        <button
          type="button"
          class="text-link hover:underline text-left"
          :aria-expanded="open.includes(node.id)"
          @click="toggle(node)"
        >
          {{ node.label }}
        </button>
        <div v-if="open.includes(node.id)" class="pl-4">
          <DimensionTree
            v-if="node.children"
            :nodes="node.children"
            :parentPath="pathOf(node)"
            @select="emit('select', $event)"
            @expand="emit('expand', $event)"
          />
          <p v-else role="status" class="text-record-value">Loading</p>
        </div>
      </template>
      <button
        v-else
        type="button"
        class="text-link hover:underline text-left"
        @click="emit('select', pathOf(node))"
      >
        {{ node.label }}
      </button>
    </li>
  </ul>
</template>
