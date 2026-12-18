<script setup lang="ts">
import { Dropdown as VDropdown } from "floating-vue";
import { computed } from "vue";
import type { IRowActionItem } from "../../../types/types";
import Button from "../Button.vue";
import ActionMenuItem from "./control/ActionMenuItem.vue";

const props = defineProps<{
  actions: IRowActionItem[];
}>();

const singleAction = computed(() =>
  props.actions.length === 1 ? props.actions[0] : undefined
);
</script>

<template>
  <div class="[&_button]:text-table-row">
    <Button
      v-if="singleAction"
      :id="singleAction.id"
      type="inline"
      :icon="singleAction.icon"
      :iconOnly="true"
      :label="singleAction.label"
      @click="singleAction.onSelect()"
    />
    <VDropdown
      v-else-if="actions.length > 1"
      :distance="4"
      placement="bottom-start"
      :triggers="['click']"
    >
      <Button
        type="inline"
        icon="more-vert"
        :iconOnly="true"
        label="Row actions"
      />
      <template #popper="{ hide }">
        <ul class="bg-form p-[10px] min-w-[200px] border border-form">
          <ActionMenuItem
            v-for="action in actions"
            :key="action.id"
            :id="action.id"
            :icon="action.icon"
            :label="action.label"
            @click="
              hide();
              action.onSelect();
            "
          />
        </ul>
      </template>
    </VDropdown>
  </div>
</template>
