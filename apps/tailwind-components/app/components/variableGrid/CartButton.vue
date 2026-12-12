<script setup lang="ts">
import Button from "../Button.vue";

defineProps<{ count: number }>();
</script>

<template>
  <Button
    type="secondary"
    icon="shopping-cart"
    label="Cart"
    aria-haspopup="dialog"
  >
    <span
      class="ml-2 inline-flex min-w-6 items-center justify-center rounded-full bg-button-primary px-2 text-body-xs font-bold text-button-primary"
    >
      {{ count }}
    </span>
  </Button>
</template>
