<script setup lang="ts">
import { computed } from "vue";
import Button from "../../Button.vue";
import { Dropdown as VDropdown } from "floating-vue";
import Checkbox from "../../input/Checkbox.vue";
import ActionMenuItem from "./ActionMenuItem.vue";

const props = withDefaults(
  defineProps<{
    numberOfSelectedRows: number;
    allRowsSelected: boolean;
    canUpdate: boolean;
    canDelete: boolean;
    canModifySelection: boolean;
    showViewDetails?: boolean;
    /** "menu" renders the controls as items of a surrounding <ul> menu */
    variant?: "toolbar" | "menu";
  }>(),
  { showViewDetails: true, variant: "toolbar" }
);

const emit = defineEmits<{
  (e: "rowAction", payload: { action: string }): void;
}>();

interface IRowAction {
  action: string;
  label: string;
  icon: string;
  disabled?: boolean;
}

const noRowsSelected = computed(() => props.numberOfSelectedRows === 0);
const singleRowSelected = computed(() => props.numberOfSelectedRows === 1);

const selectActions: IRowAction[] = [
  {
    action: "select-all-on-page",
    label: "All on this page",
    icon: "checklist",
  },
  { action: "select-none", label: "None", icon: "cross" },
  { action: "select-drafts", label: "Drafts", icon: "docs" },
];

const selectionActions = computed<IRowAction[]>(() => [
  ...(props.canDelete
    ? [
        {
          action: "delete-selection",
          label: "Delete selection",
          icon: "trash",
          disabled: noRowsSelected.value || !props.canModifySelection,
        },
      ]
    : []),
  ...(props.canUpdate
    ? [
        {
          action: "edit-selection",
          label: "Edit selection",
          icon: "edit",
          disabled: !singleRowSelected.value || !props.canModifySelection,
        },
      ]
    : []),
  ...(props.showViewDetails
    ? [
        {
          action: "view-details",
          label: "View details",
          icon: "info",
          disabled: !singleRowSelected.value,
        },
      ]
    : []),
]);

function emitAction(action: string) {
  emit("rowAction", { action });
}
</script>

<template>
  <template v-if="variant === 'menu'">
    <li class="px-[15px] py-[10px] text-disabled">Select</li>
    <ActionMenuItem
      v-for="item in selectActions"
      :key="item.action"
      :icon="item.icon"
      :label="item.label"
      @click="emitAction(item.action)"
    />
    <li
      v-if="selectionActions.length"
      aria-hidden="true"
      class="my-[5px] border-t border-form"
    />
    <ActionMenuItem
      v-for="item in selectionActions"
      :key="item.action"
      :icon="item.icon"
      :label="item.label"
      :disabled="item.disabled"
      @click="emitAction(item.action)"
    />
  </template>
  <div
    v-else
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
                v-for="item in selectActions"
                :key="item.action"
                class="px-[15px] py-[10px] text-title-contrast-pop hover:bg-button-secondary-hover hover:cursor-pointer"
                @click="emitAction(item.action)"
              >
                {{ item.label }}
              </li>
            </ul>
          </div>
        </template>
      </VDropdown>
    </div>
    <div class="self-stretch my-2 -mx-2 border-l border-theme"></div>
    <div class="flex flex-row items-center gap-2 pl-2">
      <Button
        v-for="item in selectionActions"
        :key="item.action"
        :icon-only="true"
        :icon="item.icon"
        type="inline"
        :label="item.label"
        :disabled="item.disabled"
        @click="emitAction(item.action)"
      />
    </div>
  </div>
</template>
