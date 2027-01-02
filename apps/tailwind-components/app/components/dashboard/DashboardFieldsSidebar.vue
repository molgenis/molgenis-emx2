<script setup lang="ts">
import type { IColumn } from "../../../../metadata-utils/src/types";
import type { IFieldNode } from "../../utils/dashboard/dimensionNodes";
import { useFieldsTreeState } from "../../composables/useFieldsTreeState";
import FieldsOpenButton from "../fields/FieldsOpenButton.vue";
import FieldsSideDialog from "../fields/FieldsSideDialog.vue";
import FieldsTree from "../fields/FieldsTree.vue";

interface IFieldsSidebar {
  rootLabel: string;
  load: (trail: IColumn[]) => Promise<IFieldNode[]>;
}

defineProps<IFieldsSidebar>();

const state = useFieldsTreeState();

const closeAfterDragStarts = (hide: () => void) => requestAnimationFrame(hide);

defineEmits<{
  add: [node: IFieldNode];
  dragStart: [node: IFieldNode];
  dragEnd: [];
}>();
</script>

<template>
  <FieldsSideDialog title="Add to dashboard">
    <template #button>
      <FieldsOpenButton
        type="primary"
        icon="plus"
        label="Add to dashboard"
        data-fields-open
      />
    </template>
    <template #default="{ hide }">
      <FieldsTree
        :rootLabel="rootLabel"
        :load="load"
        :state="state"
        @add="
          (node) => {
            $emit('add', node);
            hide();
          }
        "
        @dragStart="
          (node) => {
            $emit('dragStart', node);
            closeAfterDragStarts(hide);
          }
        "
        @dragEnd="$emit('dragEnd')"
      />
    </template>
  </FieldsSideDialog>
</template>
