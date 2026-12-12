<script setup lang="ts">
import { computed } from "vue";

const props = withDefaults(
  defineProps<{
    count: number;
    max?: number;
    label?: string;
  }>(),
  { max: 99 }
);

const shown = computed(() =>
  props.count > props.max ? `${props.max}+` : String(props.count)
);
</script>

<template>
  <span
    class="inline-flex h-6 min-w-6 shrink-0 items-center justify-center rounded-full bg-button-cart-count px-1 text-body-xs leading-none text-button-cart-count"
  >
    <span aria-hidden="true">{{ shown }}</span>
    <span class="sr-only">{{ label ? `${count} ${label}` : count }}</span>
  </span>
</template>
