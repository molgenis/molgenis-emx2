<script setup lang="ts">
import type { CheckState } from "../../../types/variableGrid";

defineProps<{
  label: string;
  state: CheckState;
  disabled: boolean;
}>();
defineEmits<{ toggle: [] }>();
</script>

<template>
  <InputCheckbox
    tabindex="-1"
    :aria-label="label"
    :model-value="state === 'checked'"
    :indeterminate="state === 'indeterminate'"
    :disabled="disabled"
    @update:model-value="$emit('toggle')"
  />
</template>
