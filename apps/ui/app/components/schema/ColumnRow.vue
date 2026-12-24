<script setup lang="ts">
import { computed } from "vue";
import BaseIcon from "../../../../tailwind-components/app/components/BaseIcon.vue";
import Button from "../../../../tailwind-components/app/components/Button.vue";
import TableCell from "../../../../tailwind-components/app/components/TableCell.vue";
import TableRow from "../../../../tailwind-components/app/components/TableRow.vue";
import {
  columnDragHandleId,
  filledValues,
  type IEditorColumn,
} from "../../util/schemaEditorUtils";
import ColumnBadges from "./ColumnBadges.vue";
import LocalizedValues from "./LocalizedValues.vue";
import RowActions from "./RowActions.vue";

const props = defineProps<{
  column: IEditorColumn;
  position: number;
  tableName: string;
  schemaName: string;
  canEdit: boolean;
  showOwner: boolean;
  struck: boolean;
}>();

const emit = defineEmits<{
  toggleDrop: [column: IEditorColumn];
  edit: [column: IEditorColumn];
  insertAfter: [position: number, ownerTable: string];
  moveBy: [position: number, offset: number];
}>();

const hasLabel = computed(() => filledValues(props.column.labels).length > 0);
</script>

<template>
  <TableRow
    class="group hover:bg-hover"
    :class="{ 'line-through': struck }"
    disabled
  >
    <TableCell class="relative font-bold text-link">
      <RowActions v-if="canEdit">
        <Button
          :id="`drop-column-${tableName}-${position}`"
          type="inline"
          size="small"
          :icon="column.drop ? 'restart-alt' : 'trash'"
          iconOnly
          :label="
            column.drop
              ? `Keep column ${column.name}`
              : `Delete column ${column.name}`
          "
          @click="emit('toggleDrop', column)"
        />
        <Button
          :id="`edit-column-${tableName}-${position}`"
          type="inline"
          size="small"
          icon="edit"
          iconOnly
          :label="`Edit column ${column.name}`"
          @click="emit('edit', column)"
        />
        <Button
          :id="`insert-column-${tableName}-${position}`"
          type="inline"
          size="small"
          icon="plus"
          iconOnly
          :label="`Add column after ${column.name}`"
          @click="emit('insertAfter', position + 1, column.table)"
        />
      </RowActions>
      <span class="break-words">{{ column.name }}</span>
      <span
        v-if="column.semantics?.length"
        class="block font-normal text-body-sm truncate"
        :title="column.semantics.join(', ')"
      >
        {{ column.semantics.join(", ") }}
      </span>
    </TableCell>
    <TableCell v-if="showOwner" class="break-words">
      {{ column.table }}
    </TableCell>
    <TableCell>
      <ColumnBadges :column="column" :schemaName="schemaName" />
    </TableCell>
    <TableCell>
      <LocalizedValues :values="column.labels" />
      <LocalizedValues
        :values="column.descriptions"
        :class="{ 'text-body-sm text-input-description': hasLabel }"
      />
    </TableCell>
    <td
      v-if="canEdit"
      class="py-2.5 pl-2.5 pr-0 border-b border-gray-200 align-middle"
    >
      <button
        :id="columnDragHandleId(tableName, position)"
        type="button"
        class="column-drag-handle flex cursor-grab active:cursor-grabbing text-border hover:text-title-contrast focus-visible:outline"
        :aria-label="`Reorder column ${column.name}: drag, or press arrow up or arrow down`"
        @keydown.up.prevent="emit('moveBy', position, -1)"
        @keydown.down.prevent="emit('moveBy', position, 1)"
      >
        <BaseIcon name="equal" :width="24" />
      </button>
    </td>
  </TableRow>
</template>
