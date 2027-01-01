<script setup lang="ts">
import Button from "../Button.vue";

defineProps<{ label: string; icon: string; disabled?: boolean }>();
</script>

<template>
  <Button
    type="outline"
    size="small"
    :icon="icon"
    :label="label"
    :disabled="disabled"
  />
</template>
