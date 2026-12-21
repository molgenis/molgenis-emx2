<script setup lang="ts">
import { computed, nextTick } from "vue";
import { VueDraggableNext } from "vue-draggable-next";
import BaseIcon from "../../../../tailwind-components/app/components/BaseIcon.vue";
import Button from "../../../../tailwind-components/app/components/Button.vue";
import ContentBlock from "../../../../tailwind-components/app/components/content/ContentBlock.vue";
import DefinitionList from "../../../../tailwind-components/app/components/DefinitionList.vue";
import DefinitionListDefinition from "../../../../tailwind-components/app/components/DefinitionListDefinition.vue";
import DefinitionListTerm from "../../../../tailwind-components/app/components/DefinitionListTerm.vue";
import Table from "../../../../tailwind-components/app/components/Table.vue";
import TableCell from "../../../../tailwind-components/app/components/TableCell.vue";
import TableHead from "../../../../tailwind-components/app/components/TableHead.vue";
import TableHeadRow from "../../../../tailwind-components/app/components/TableHeadRow.vue";
import TableRow from "../../../../tailwind-components/app/components/TableRow.vue";
import {
  anchorId,
  columnDefinition,
  filledValues,
  isColumnOwnerDropped,
  isCrossSchemaSubclass,
  type IEditorColumn,
  type IEditorTable,
} from "../../util/schemaEditorUtils";
import LocalizedValues from "./LocalizedValues.vue";
import RowActions from "./RowActions.vue";

const props = defineProps<{
  table: IEditorTable;
  schemaName: string;
  canEdit: boolean;
}>();

const emit = defineEmits<{
  editTable: [table: IEditorTable];
  toggleDropTable: [table: IEditorTable];
  addSubclass: [];
  addColumn: [index: number, ownerTable: string];
  editColumn: [column: IEditorColumn];
  toggleDropColumn: [column: IEditorColumn];
  moveColumn: [fromIndex: number, toIndex: number];
}>();

interface IColumnMovedEvent {
  moved?: { oldIndex: number; newIndex: number };
}

const columnKeys = new WeakMap<IEditorColumn, number>();
let nextColumnKey = 0;

const hasSubclasses = computed(() => !!props.table.subclasses?.length);

function columnKey(column: IEditorColumn): number {
  if (!columnKeys.has(column)) {
    columnKeys.set(column, nextColumnKey++);
  }
  return columnKeys.get(column)!;
}

function dragHandleId(index: number): string {
  return `drag-column-${props.table.name}-${index}`;
}

function onColumnsChanged(event: IColumnMovedEvent) {
  if (event.moved) {
    emit("moveColumn", event.moved.oldIndex, event.moved.newIndex);
  }
}

async function moveWithKeyboard(index: number, offset: number) {
  const target = index + offset;
  if (target < 0 || target >= props.table.columns.length) {
    return;
  }
  emit("moveColumn", index, target);
  await nextTick();
  document.getElementById(dragHandleId(target))?.focus();
}

function isStruck(column: IEditorColumn): boolean {
  return !!column.drop || isColumnOwnerDropped(props.table, column);
}
</script>

<template>
  <ContentBlock :id="anchorId(table.name)" class="scroll-mt-28">
    <div class="flex flex-wrap items-center gap-4 mb-5">
      <h2
        class="uppercase text-heading-4xl font-display"
        :class="{ 'line-through': table.drop }"
      >
        {{ table.name }}
      </h2>
      <span v-if="table.drop" class="text-invalid font-bold">
        Will be deleted on save
      </span>
      <div v-if="canEdit" class="flex gap-1">
        <Button
          :id="`edit-table-${table.name}`"
          type="inline"
          icon="edit"
          iconOnly
          :label="`Edit table ${table.name}`"
          @click="emit('editTable', table)"
        />
        <Button
          :id="`drop-table-${table.name}`"
          type="inline"
          :icon="table.drop ? 'restart-alt' : 'trash'"
          iconOnly
          :label="
            table.drop
              ? `Keep table ${table.name}`
              : `Delete table ${table.name}`
          "
          @click="emit('toggleDropTable', table)"
        />
      </div>
    </div>

    <DefinitionList class="mb-8">
      <template v-if="filledValues(table.labels).length">
        <DefinitionListTerm>Label</DefinitionListTerm>
        <DefinitionListDefinition>
          <LocalizedValues :values="table.labels" />
        </DefinitionListDefinition>
      </template>
      <template v-if="filledValues(table.descriptions).length">
        <DefinitionListTerm>Description</DefinitionListTerm>
        <DefinitionListDefinition>
          <LocalizedValues :values="table.descriptions" />
        </DefinitionListDefinition>
      </template>
      <template v-if="table.semantics?.length">
        <DefinitionListTerm>Semantics</DefinitionListTerm>
        <DefinitionListDefinition class="break-all">
          {{ table.semantics.join(", ") }}
        </DefinitionListDefinition>
      </template>
      <template v-if="isCrossSchemaSubclass(table, schemaName)">
        <DefinitionListTerm>Extends</DefinitionListTerm>
        <DefinitionListDefinition>
          {{ table.inheritSchemaName }}.{{ table.inheritName }}
        </DefinitionListDefinition>
      </template>
    </DefinitionList>

    <section class="mb-8">
      <div class="flex items-center gap-4 mb-2">
        <h3 class="font-display text-heading-2xl">Subclasses</h3>
        <Button
          v-if="canEdit"
          :id="`add-subclass-${table.name}`"
          type="outline"
          size="tiny"
          icon="plus"
          :label="`Add subclass`"
          @click="emit('addSubclass')"
        />
      </div>
      <p v-if="!hasSubclasses">None</p>
      <Table v-else>
        <template #head>
          <TableHeadRow>
            <TableHead v-if="canEdit" class="w-0">
              <span class="sr-only">Actions</span>
            </TableHead>
            <TableHead>Subclass</TableHead>
            <TableHead>Extends</TableHead>
            <TableHead>Description</TableHead>
          </TableHeadRow>
        </template>
        <template #body>
          <TableRow
            v-for="subclass in table.subclasses"
            :key="subclass.name"
            :id="anchorId(subclass.name)"
            class="group scroll-mt-28 hover:bg-hover"
            :class="{ 'line-through': subclass.drop }"
            disabled
          >
            <RowActions v-if="canEdit">
              <Button
                :id="`drop-subclass-${subclass.name}`"
                type="inline"
                :icon="subclass.drop ? 'restart-alt' : 'trash'"
                iconOnly
                :label="
                  subclass.drop
                    ? `Keep subclass ${subclass.name}`
                    : `Delete subclass ${subclass.name}`
                "
                @click="emit('toggleDropTable', subclass)"
              />
              <Button
                :id="`edit-subclass-${subclass.name}`"
                type="inline"
                icon="edit"
                iconOnly
                :label="`Edit subclass ${subclass.name}`"
                @click="emit('editTable', subclass)"
              />
            </RowActions>
            <TableCell class="font-bold text-link">{{
              subclass.name
            }}</TableCell>
            <TableCell>{{ subclass.inheritName }}</TableCell>
            <TableCell>
              <LocalizedValues :values="subclass.descriptions" />
            </TableCell>
          </TableRow>
        </template>
      </Table>
    </section>

    <section>
      <div class="flex items-center gap-4 mb-2">
        <h3 class="font-display text-heading-2xl">Columns</h3>
        <Button
          v-if="canEdit"
          :id="`add-column-${table.name}`"
          type="outline"
          size="tiny"
          icon="plus"
          label="Add column"
          @click="emit('addColumn', 0, table.name)"
        />
      </div>
      <p v-if="!table.columns.length">None</p>
      <table v-else class="w-full table-auto">
        <thead>
          <TableHeadRow>
            <TableHead v-if="canEdit" class="w-0">
              <span class="sr-only">Actions</span>
            </TableHead>
            <TableHead>Column</TableHead>
            <TableHead v-if="hasSubclasses">In subclass</TableHead>
            <TableHead>Definition</TableHead>
            <TableHead>Label</TableHead>
            <TableHead>Description</TableHead>
            <TableHead v-if="canEdit" class="w-0">
              <span class="sr-only">Reorder</span>
            </TableHead>
          </TableHeadRow>
        </thead>
        <VueDraggableNext
          tag="tbody"
          :modelValue="table.columns"
          :disabled="!canEdit"
          handle=".column-drag-handle"
          ghostClass="opacity-40"
          :animation="150"
          @change="onColumnsChanged"
        >
          <TableRow
            v-for="(column, index) in table.columns"
            :key="columnKey(column)"
            class="group hover:bg-hover"
            :class="{ 'line-through': isStruck(column) }"
            disabled
          >
            <RowActions v-if="canEdit">
              <Button
                :id="`drop-column-${table.name}-${index}`"
                type="inline"
                :icon="column.drop ? 'restart-alt' : 'trash'"
                iconOnly
                :label="
                  column.drop
                    ? `Keep column ${column.name}`
                    : `Delete column ${column.name}`
                "
                @click="emit('toggleDropColumn', column)"
              />
              <Button
                :id="`edit-column-${table.name}-${index}`"
                type="inline"
                icon="edit"
                iconOnly
                :label="`Edit column ${column.name}`"
                @click="emit('editColumn', column)"
              />
              <Button
                :id="`insert-column-${table.name}-${index}`"
                type="inline"
                icon="plus"
                iconOnly
                :label="`Add column after ${column.name}`"
                @click="emit('addColumn', index + 1, column.table)"
              />
            </RowActions>
            <TableCell class="font-bold text-link">
              <span class="break-words">{{ column.name }}</span>
              <span
                v-if="column.semantics?.length"
                class="block font-normal text-body-sm break-all"
              >
                {{ column.semantics.join(", ") }}
              </span>
            </TableCell>
            <TableCell v-if="hasSubclasses">{{ column.table }}</TableCell>
            <TableCell>
              <span class="break-words">{{ columnDefinition(column) }}</span>
            </TableCell>
            <TableCell>
              <LocalizedValues :values="column.labels" />
            </TableCell>
            <TableCell>
              <LocalizedValues :values="column.descriptions" />
            </TableCell>
            <td
              v-if="canEdit"
              class="w-0 py-2.5 pl-2.5 pr-0 border-b border-gray-200 align-middle"
            >
              <button
                :id="dragHandleId(index)"
                type="button"
                class="column-drag-handle flex cursor-grab active:cursor-grabbing text-border hover:text-title-contrast focus-visible:outline"
                :aria-label="`Reorder column ${column.name}: drag, or press arrow up or arrow down`"
                @keydown.up.prevent="moveWithKeyboard(index, -1)"
                @keydown.down.prevent="moveWithKeyboard(index, 1)"
              >
                <BaseIcon name="equal" :width="24" />
              </button>
            </td>
          </TableRow>
        </VueDraggableNext>
      </table>
    </section>
  </ContentBlock>
</template>
