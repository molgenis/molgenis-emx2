<script setup lang="ts">
import type { IColumn } from "../../../../metadata-utils/src/types";
import type { IFieldNode } from "../../utils/dashboard/dimensionNodes";
import Button from "../Button.vue";
import FieldsTree from "../fields/FieldsTree.vue";
import SideModal from "../SideModal.vue";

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
  <SideModal
    :modal="false"
    :fullScreen="false"
    :includeFooter="false"
    type="light"
  >
    <template #button>
      <Button
        type="outline"
        icon="plus"
        label="Add to dashboard"
        data-fields-open
      />
    </template>
    <template #default>
      <section aria-label="Add to dashboard" class="flex flex-col gap-3 p-6">
        <h2 class="pr-10 font-display text-heading-xl text-record-heading">
          Add to dashboard
        </h2>
        <FieldsTree
          :rootLabel="rootLabel"
          :load="load"
          @add="(node, to) => $emit('add', node, to)"
          @dragStart="$emit('dragStart', $event)"
          @dragEnd="$emit('dragEnd')"
        />
      </section>
    </template>
  </SideModal>
</template>
