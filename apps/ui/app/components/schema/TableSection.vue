<script setup lang="ts">
import { computed, nextTick } from "vue";
import { VueDraggableNext } from "vue-draggable-next";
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
  columnDragHandleId,
  filledValues,
  isColumnOwnerDropped,
  isCrossSchemaSubclass,
  type IEditorColumn,
  type IEditorTable,
} from "../../util/schemaEditorUtils";
import ColumnRow from "./ColumnRow.vue";
import LocalizedValues from "./LocalizedValues.vue";
import RowActions from "./RowActions.vue";

const props = defineProps<{
  table: IEditorTable;
  schemaName: string;
  canEdit: boolean;
}>();

const emit = defineEmits<{
  previewForm: [tableName: string];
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

const SWAP_ANIMATION_MS = 150;
const MAX_ANIMATED_COLUMNS = 100;

const columnKeys = new WeakMap<IEditorColumn, number>();
let nextColumnKey = 0;

const hasSubclasses = computed(() => !!props.table.subclasses?.length);
const swapAnimationMs = computed(() =>
  props.table.columns.length > MAX_ANIMATED_COLUMNS ? 0 : SWAP_ANIMATION_MS
);

function columnKey(column: IEditorColumn): string {
  if (column.oldName !== undefined) {
    return `saved:${column.oldName}`;
  }
  if (!columnKeys.has(column)) {
    columnKeys.set(column, nextColumnKey++);
  }
  return `new:${columnKeys.get(column)}`;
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
  document
    .getElementById(columnDragHandleId(props.table.name, target))
    ?.focus();
}

function isStruck(column: IEditorColumn): boolean {
  return !!column.drop || isColumnOwnerDropped(props.table, column);
}
</script>

<template>
  <ContentBlock
    :id="anchorId(table.name)"
    class="scroll-mt-28 [content-visibility:auto] [contain-intrinsic-size:auto_1000px]"
  >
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
      <div class="flex gap-1">
        <Button
          :id="`preview-form-${table.name}`"
          type="inline"
          icon="visible"
          iconOnly
          :label="`Preview the form of ${table.name}`"
          @click="emit('previewForm', table.name)"
        />
        <Button
          v-if="canEdit"
          :id="`edit-table-${table.name}`"
          type="inline"
          icon="edit"
          iconOnly
          :label="`Edit table ${table.name}`"
          @click="emit('editTable', table)"
        />
        <Button
          v-if="canEdit"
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
            <TableCell class="relative font-bold text-link">
              <RowActions>
                <Button
                  :id="`preview-form-${subclass.name}`"
                  type="inline"
                  size="small"
                  icon="visible"
                  iconOnly
                  :label="`Preview the form of ${subclass.name}`"
                  @click="emit('previewForm', subclass.name)"
                />
                <Button
                  v-if="canEdit"
                  :id="`drop-subclass-${subclass.name}`"
                  type="inline"
                  size="small"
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
                  v-if="canEdit"
                  :id="`edit-subclass-${subclass.name}`"
                  type="inline"
                  size="small"
                  icon="edit"
                  iconOnly
                  :label="`Edit subclass ${subclass.name}`"
                  @click="emit('editTable', subclass)"
                />
              </RowActions>
              <span>{{ subclass.name }}</span>
            </TableCell>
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
      <table v-else class="w-full table-fixed">
        <colgroup>
          <col :class="hasSubclasses ? 'w-[19%]' : 'w-[22%]'" />
          <col v-if="hasSubclasses" class="w-[14%]" />
          <col :class="hasSubclasses ? 'w-[28%]' : 'w-[33%]'" />
          <col />
          <col v-if="canEdit" class="w-11" />
        </colgroup>
        <thead>
          <TableHeadRow>
            <TableHead>Column</TableHead>
            <TableHead v-if="hasSubclasses">In subclass</TableHead>
            <TableHead>Definition</TableHead>
            <TableHead>Label and description</TableHead>
            <TableHead v-if="canEdit">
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
          :animation="swapAnimationMs"
          @change="onColumnsChanged"
        >
          <ColumnRow
            v-for="(column, index) in table.columns"
            :key="columnKey(column)"
            :column="column"
            :position="index"
            :tableName="table.name"
            :schemaName="schemaName"
            :canEdit="canEdit"
            :showOwner="hasSubclasses"
            :struck="isStruck(column)"
            @toggleDrop="(target) => emit('toggleDropColumn', target)"
            @edit="(target) => emit('editColumn', target)"
            @insertAfter="(at, owner) => emit('addColumn', at, owner)"
            @moveBy="moveWithKeyboard"
          />
        </VueDraggableNext>
      </table>
    </section>
  </ContentBlock>
</template>
