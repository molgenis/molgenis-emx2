<script setup lang="ts">
import { computed, nextTick, reactive, toRaw, watch } from "vue";
import type {
  IColumn,
  IRow,
  ITableMetaData,
} from "../../../../metadata-utils/src/types";
import { getInitialFormValues } from "../../utils/typeUtils";
import { itemKey } from "../../utils/itemKey";
import BaseIcon from "../BaseIcon.vue";
import Button from "../Button.vue";
import Message from "../Message.vue";
import PartsRecord from "./PartsRecord.vue";

const props = defineProps<{
  id: string;
  column: IColumn;
  tables: ITableMetaData[];
  path: string;
  errors: Record<string, string>;
  error?: string | null;
  ownerName?: string;
  disabled?: boolean;
}>();
const items = defineModel<IRow[] | null>();

const table = computed(() =>
  props.tables.find((table) => table.id === props.column.refTableId)
);
const addLabel = computed(() =>
  props.ownerName
    ? `Add item to ${props.column.label} of ${props.ownerName}`
    : `Add item to ${props.column.label}`
);

const itemName = (item: IRow, index: number) =>
  String(item.label || `${props.column.label} item ${index + 1}`);
const partId = (index: number, part: string) => `${props.id}-${index}-${part}`;

const opened = reactive(new Set<number>());
const isOpen = (item: IRow) => opened.has(itemKey(toRaw(item)));

function toggle(item: IRow) {
  const key = itemKey(toRaw(item));
  if (!opened.delete(key)) opened.add(key);
}

watch(
  () => props.errors,
  (errors) => {
    const failing = Object.keys(errors);
    items.value?.forEach((item, index) => {
      const itemPath = `${props.path}[${index}]`;
      const hasError = failing.some(
        (path) => path === itemPath || path.startsWith(`${itemPath}.`)
      );
      if (hasError) opened.add(itemKey(toRaw(item)));
    });
  },
  { immediate: true }
);

async function focus(...ids: string[]) {
  await nextTick();
  ids
    .map((id) => document.getElementById(id))
    .find((element) => element && !element.hasAttribute("disabled"))
    ?.focus();
}

async function add() {
  const added = getInitialFormValues(table.value!);
  opened.add(itemKey(added));
  items.value = [...(items.value ?? []), added];
  await nextTick();
  document
    .getElementById(partId(items.value.length - 1, "item"))
    ?.querySelector<HTMLElement>("input, textarea")
    ?.focus();
}

function move(index: number, step: -1 | 1) {
  const reordered = [...items.value!];
  const [item] = reordered.splice(index, 1) as [IRow];
  reordered.splice(index + step, 0, item);
  items.value = reordered;
  const [same, other] = step < 0 ? ["up", "down"] : ["down", "up"];
  focus(partId(index + step, same!), partId(index + step, other!));
}

function remove(index: number) {
  const remaining = items.value!.filter((_, i) => i !== index);
  items.value = remaining;
  const next = Math.min(index, remaining.length - 1);
  focus(next < 0 ? `${props.id}-add` : partId(next, "remove"));
}
</script>

<template>
  <fieldset :id="id" class="pb-4">
    <legend class="text-title-contrast font-bold">{{ column.label }}</legend>
    <p v-if="column.description" class="text-input-description text-body-sm">
      {{ column.description }}
    </p>
    <Message v-if="error" invalid :id="`${id}-input-error`">
      {{ error }}
    </Message>
    <Message v-if="!table" invalid :id="`${id}-no-table`">
      No definition for table {{ column.refTableId }}
    </Message>
    <template v-else>
      <ol class="flex flex-col gap-3 py-2">
        <li
          v-for="(item, index) in items ?? []"
          :key="itemKey(toRaw(item))"
          :id="partId(index, 'item')"
          role="group"
          :aria-label="itemName(item, index)"
          class="border border-input rounded-3px p-3"
        >
          <div class="flex items-center justify-between gap-2">
            <button
              type="button"
              class="flex grow items-center gap-2 text-left text-title-contrast font-bold"
              :aria-expanded="isOpen(item)"
              :aria-controls="partId(index, 'fields')"
              @click="toggle(item)"
            >
              <BaseIcon
                :name="isOpen(item) ? 'CaretDown' : 'CaretRight'"
                :width="18"
              />
              {{ itemName(item, index) }}
            </button>
            <div v-if="!disabled" class="flex gap-1">
              <Button
                :id="partId(index, 'up')"
                type="inline"
                size="tiny"
                icon="ArrowUp"
                iconOnly
                :label="`Move ${itemName(item, index)} up`"
                :disabled="index === 0"
                @click="move(index, -1)"
              />
              <Button
                :id="partId(index, 'down')"
                type="inline"
                size="tiny"
                icon="ArrowDown"
                iconOnly
                :label="`Move ${itemName(item, index)} down`"
                :disabled="index === (items?.length ?? 0) - 1"
                @click="move(index, 1)"
              />
              <Button
                :id="partId(index, 'remove')"
                type="inline"
                size="tiny"
                icon="Cross"
                iconOnly
                :label="`Remove ${itemName(item, index)}`"
                @click="remove(index)"
              />
            </div>
          </div>
          <Message
            v-if="errors[`${path}[${index}]`]"
            invalid
            :id="partId(index, 'error')"
          >
            {{ errors[`${path}[${index}]`] }}
          </Message>
          <div v-show="isOpen(item)" :id="partId(index, 'fields')">
            <PartsRecord
              :table="table"
              :tables="tables"
              :values="item"
              :path="`${path}[${index}]`"
              :errors="errors"
              :name="itemName(item, index)"
              :disabled="disabled"
            />
          </div>
        </li>
      </ol>
      <Button
        v-if="!disabled"
        :id="`${id}-add`"
        type="outline"
        size="small"
        icon="Plus"
        :label="addLabel"
        @click="add"
      />
    </template>
  </fieldset>
</template>
