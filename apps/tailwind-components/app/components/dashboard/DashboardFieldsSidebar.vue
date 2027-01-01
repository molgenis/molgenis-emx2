<script setup lang="ts">
import { ref } from "vue";
import type { IColumn } from "../../../../metadata-utils/src/types";
import type { IFieldNode } from "../../utils/dashboard/dimensionNodes";
import Button from "../Button.vue";
import FieldsTree from "../fields/FieldsTree.vue";

interface IFieldsSidebar {
  rootLabel: string;
  load: (trail: IColumn[]) => Promise<IFieldNode[]>;
}

defineProps<IFieldsSidebar>();

defineEmits<{
  add: [node: IFieldNode, to: "chart" | "pivot" | "count"];
  dragStart: [node: IFieldNode];
  dragEnd: [];
}>();

const open = ref(true);
</script>

<template>
  <aside
    aria-label="Add to dashboard"
    class="flex flex-col gap-2 min-w-0 lg:shrink-0"
    :class="open ? 'lg:w-80' : ''"
  >
    <div class="flex items-center gap-2">
      <h2 v-show="open" class="flex-1 font-bold text-record-heading">
        Add to dashboard
      </h2>
      <Button
        type="text"
        size="small"
        iconOnly
        :icon="open ? 'double-arrow-left' : 'double-arrow-right'"
        :label="open ? 'Hide field list' : 'Show field list'"
        :aria-expanded="open"
        aria-controls="dashboard-fields-panel"
        @click="open = !open"
      />
    </div>
    <div v-show="open" id="dashboard-fields-panel" class="min-w-0">
      <FieldsTree
        :rootLabel="rootLabel"
        :load="load"
        @add="(node, to) => $emit('add', node, to)"
        @dragStart="$emit('dragStart', $event)"
        @dragEnd="$emit('dragEnd')"
      />
    </div>
  </aside>
</template>
