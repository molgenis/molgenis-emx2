<script setup lang="ts">
import { computed } from "vue";
import Button from "../../Button.vue";
import { Dropdown as VDropdown } from "floating-vue";
import Checkbox from "../../input/Checkbox.vue";

const props = withDefaults(
  defineProps<{
    numberOfSelectedRows: number;
    allRowsSelected: boolean;
    canUpdate: boolean;
    canDelete: boolean;
    canModifySelection: boolean;
    showViewDetails?: boolean;
  }>(),
  {
    showViewDetails: true,
  }
);

const emit = defineEmits<{
  (e: "rowAction", payload: { action: string }): void;
}>();

const noRowsSelected = computed(() => props.numberOfSelectedRows === 0);

const singleRowSelected = computed(() => props.numberOfSelectedRows === 1);
</script>

<template>
  <div
    class="inline-flex flex-row items-center gap-2 px-2 group border border-theme rounded-base [background-image:var(--background-color-bulk-gradient)]"
  >
    <div>
      <VDropdown
        aria-id="drop-it"
        :distance="18"
        :skidding="-4"
        placement="bottom-start"
        :triggers="['click']"
        :popper-triggers="['hover', 'click']"
      >
        <div class="flex items-center pl-2 pr-2 gap-2">
          <Checkbox
            :model-value="allRowsSelected && numberOfSelectedRows > 0"
            :indeterminate="!allRowsSelected && numberOfSelectedRows > 0"
            :prevent-click="true"
          >
          </Checkbox>
          <Button
            :icon-only="true"
            icon="caret-down"
            type="inline"
            label="toggle row selection dropdown"
          />
        </div>

        <template #popper>
          <div class="bg-form p-[10px] w-[180px] border border-form">
            <ul>
              <li class="px-[15px] py-[10px] text-disabled">Select</li>
              <li
                class="px-[15px] py-[10px] text-title-contrast-pop hover:bg-button-secondary-hover hover:cursor-pointer"
                @click="emit('rowAction', { action: 'select-all-on-page' })"
              >
                All on this page
              </li>
              <li
                class="px-[15px] py-[10px] text-title-contrast-pop hover:bg-button-secondary-hover hover:cursor-pointer"
                @click="emit('rowAction', { action: 'select-none' })"
              >
                None
              </li>
              <li
                class="px-[15px] py-[10px] text-title-contrast-pop hover:bg-button-secondary-hover hover:cursor-pointer"
                @click="emit('rowAction', { action: 'select-drafts' })"
              >
                Drafts
              </li>
            </ul>
          </div>
        </template>
      </VDropdown>
    </div>
    <div class="self-stretch my-2 -mx-2 border-l border-theme"></div>
    <div class="flex flex-row items-center gap-2 pl-2">
      <Button
        v-if="canDelete"
        :icon-only="true"
        icon="trash"
        type="inline"
        label="Delete selection"
        :disabled="noRowsSelected || !canModifySelection"
        @click="emit('rowAction', { action: 'delete-selection' })"
      />
      <Button
        v-if="canUpdate"
        :icon-only="true"
        icon="edit"
        type="inline"
        label="Edit"
        :disabled="noRowsSelected || !singleRowSelected || !canModifySelection"
        @click="emit('rowAction', { action: 'edit-selection' })"
      />
      <Button
        v-if="showViewDetails"
        :icon-only="true"
        icon="info"
        type="inline"
        label="View details"
        :disabled="noRowsSelected || !singleRowSelected"
        @click="emit('rowAction', { action: 'view-details' })"
      />
    </div>
  </div>
</template>
