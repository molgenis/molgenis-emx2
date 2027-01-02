<script setup lang="ts">
import Button from "../Button.vue";

withDefaults(
  defineProps<{
    label: string;
    icon: string;
    disabled?: boolean;
    type?: "primary" | "outline";
  }>(),
  { type: "outline" }
);
</script>

<template>
  <Button
    :type="type"
    size="small"
    :icon="icon"
    :label="label"
    :disabled="disabled"
  />
</template>
