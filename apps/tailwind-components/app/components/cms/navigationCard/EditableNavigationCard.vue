<script setup lang="ts">
import { ref } from "vue";

import NavigationCard from "./NavigationCard.vue";
import ComponentActions from "../ComponentActions.vue";
import {
  actionsToolbarShowDelay,
  actionsToolbarHideDelay,
} from "../../../utils/cms/constants.ts";

import type { INavigationCards } from "../../../../types/cms";

withDefaults(defineProps<INavigationCards & { isEditable?: boolean }>(), {
  isEditable: false,
});

const emit = defineEmits(["add", "edit", "delete", "move"]);
const showMenu = ref<boolean>(false);
</script>

<template>
  <VMenu
    v-if="isEditable"
    v-model:show="showMenu"
    :popperTriggers="['hover', 'focus']"
    :delay="{ show: actionsToolbarShowDelay, hide: actionsToolbarHideDelay }"
    placement="bottom-start"
    noAutoFocus
  >
    <template #popper>
      <ComponentActions
        name="NavigationCard"
        :id="`${id}-toolbar`"
        :aria-controls="id"
        @add="$emit('add')"
        @edit="$emit('edit')"
        @delete="$emit('delete')"
        @move="$emit('move', $event)"
      />
    </template>
    <NavigationCard v-bind="$props" />
  </VMenu>
  <NavigationCard v-else v-bind="$props" />
</template>
