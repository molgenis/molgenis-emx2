<script setup lang="ts">
import Button from "../../../tailwind-components/app/components/Button.vue";

defineProps<{
  label: string;
  /** Names the button for screen readers, starting with the label */
  description: string;
  selected: boolean;
}>();
</script>

<template>
  <Button
    type="filterWell"
    size="tiny"
    class="mx-auto min-w-12"
    :class="{ '!bg-button-primary !text-button-primary': selected }"
    :label="label"
    :aria-label="description"
    :aria-pressed="selected"
  />
</template>
