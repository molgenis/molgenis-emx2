<script setup lang="ts">
import type { IColumn } from "../../../../metadata-utils/src/types";
import type { IFieldNode } from "../../utils/dashboard/dimensionNodes";
import Button from "../Button.vue";
import FieldsSideDialog from "../fields/FieldsSideDialog.vue";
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
</script>

<template>
  <FieldsSideDialog title="Add to dashboard" :modal="false">
    <template #button>
      <Button
        type="outline"
        size="small"
        icon="plus"
        label="Add to dashboard"
        data-fields-open
      />
    </template>
    <FieldsTree
      :rootLabel="rootLabel"
      :load="load"
      @add="(node, to) => $emit('add', node, to)"
      @dragStart="$emit('dragStart', $event)"
      @dragEnd="$emit('dragEnd')"
    />
  </FieldsSideDialog>
</template>
