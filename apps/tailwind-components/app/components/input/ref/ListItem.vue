<script setup lang="ts">
import { computed } from "vue";
import { columnValueToString } from "../../../utils/columnValueToString";
import Button from "../../Button.vue";
import RecordAccordion from "../../display/RecordAccordion.vue";

import type {
  columnValueObject,
  ITableMetaData,
} from "../../../../../metadata-utils/src/types";
import DraftLabel from "~/components/label/DraftLabel.vue";

const props = withDefaults(
  defineProps<{
    refData: columnValueObject;
    refMetadata: ITableMetaData;
    refLabel?: string;
    canEdit?: boolean;
  }>(),
  {
    canEdit: true,
  }
);

const emits = defineEmits<{
  (e: "remove", row: columnValueObject): void;
  (e: "duplicate", row: columnValueObject): void;
  (e: "edit", row: columnValueObject): void;
  (e: "expand", row: columnValueObject): void;
}>();

const label = computed<string | undefined>(() => {
  if (props.refData) {
    return toLabel(props.refData);
  }
});

function toLabel(row: columnValueObject) {
  return columnValueToString(row, props.refLabel ?? "");
}
</script>

<template>
  <li :id="`input-refback-item-${label}`">
    <RecordAccordion
      :columns="refMetadata.columns"
      :row="refData"
      :title-template="refLabel"
      @expand="emits('expand', refData)"
    >
      <template v-if="refData.mg_draft" #labelPostfix>
        <DraftLabel />
      </template>
      <template #toolbar>
        <div
          class="flex items-center gap-2 text-button-text"
          v-if="props.canEdit"
        >
          <Button
            :id="`input-refback-item-${label}-btn-remove`"
            class="hover:bg-button-secondary-hover"
            :icon-only="true"
            :aria-haspopup="true"
            icon="trash"
            type="inline"
            label="Remove"
            @click.stop="$emit('remove', refData)"
          />
          <!-- <Button not yet implemented
            :icon-only="true"
            icon="copy"
            type="inline"
            label="Duplicate"
            @click.stop="$emit('duplicate', refData)"
          ></Button> -->
          <Button
            :id="`input-refback-item-${label}-btn-remove`"
            class="hover:bg-button-secondary-hover"
            :icon-only="true"
            :aria-controls="`input-refback-item-${label}-content-record`"
            :aria-haspopup="true"
            icon="edit"
            type="inline"
            label="Edit"
            @click.stop="$emit('edit', refData)"
          />
        </div>
      </template>
    </RecordAccordion>
  </li>
</template>
