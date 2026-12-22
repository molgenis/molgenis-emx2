<script setup lang="ts">
import { Dropdown as VDropdown } from "floating-vue";
import { computed, ref, useTemplateRef } from "vue";
import type { RowActionItem } from "../../../types/types";
import Button from "../Button.vue";
import ActionMenuItem from "./control/ActionMenuItem.vue";

interface RowActionsProps {
  actions: RowActionItem[];
  accessibleRowLabel: string;
  asMenu?: boolean;
}

const props = defineProps<RowActionsProps>();

const forRow = computed(() => `for ${props.accessibleRowLabel}`);

const singleAction = computed(() =>
  !props.asMenu && props.actions.length === 1 ? props.actions[0] : undefined
);

const menuShown = ref(false);
const menuButton = useTemplateRef<InstanceType<typeof Button>>("menuButton");
const menuList = useTemplateRef<HTMLUListElement>("menuList");

function focusMenuButton() {
  menuButton.value?.$el.focus();
}

function menuHasFocus() {
  const focused = document.activeElement;
  if (!focused || focused === document.body || !menuList.value) {
    return false;
  }
  return focused.contains(menuList.value) || menuList.value.contains(focused);
}

function returnFocusToMenuButton() {
  if (menuHasFocus()) {
    focusMenuButton();
  }
}

function selectMenuAction(action: RowActionItem, hideMenu: () => void) {
  focusMenuButton();
  hideMenu();
  action.onSelect();
}
</script>

<template>
  <div class="[&_button]:text-table-row">
    <Button
      v-if="singleAction"
      type="inline"
      :icon="singleAction.icon"
      :iconOnly="true"
      :label="singleAction.label"
      :aria-haspopup="singleAction.opensDialog ? 'dialog' : undefined"
      @click="singleAction.onSelect()"
    >
      {{ forRow }}
    </Button>
    <VDropdown
      v-else-if="actions.length"
      v-model:shown="menuShown"
      :distance="4"
      placement="bottom-start"
      :triggers="['click']"
      @apply-hide="returnFocusToMenuButton"
    >
      <Button
        ref="menuButton"
        type="inline"
        icon="more-vert"
        :iconOnly="true"
        label="Row actions"
        :aria-expanded="menuShown"
      >
        {{ forRow }}
      </Button>
      <template #popper="{ hide }">
        <ul
          ref="menuList"
          class="bg-form p-[10px] min-w-[200px] border border-form"
          :aria-label="`Row actions ${forRow}`"
        >
          <ActionMenuItem
            v-for="action in actions"
            :key="action.label"
            :icon="action.icon"
            :label="action.label"
            :opensDialog="action.opensDialog"
            @click="selectMenuAction(action, hide)"
          />
        </ul>
      </template>
    </VDropdown>
  </div>
</template>
