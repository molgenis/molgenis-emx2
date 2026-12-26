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

const COMPACT = new Intl.NumberFormat("en", {
  notation: "compact",
  maximumFractionDigits: 1,
});
const shown = computed(() => {
  if (props.count > props.max) return `${props.max}+`;
  return props.count < 1000
    ? String(props.count)
    : COMPACT.format(props.count).replace("K", "k");
});
const exact = computed(() => props.count.toLocaleString("en-US"));
</script>

<template>
  <span
    class="inline-flex h-6 min-w-6 shrink-0 items-center justify-center rounded-full bg-button-cart-count px-1 text-body-xs leading-none text-button-cart-count"
  >
    <span aria-hidden="true">{{ shown }}</span>
    <span class="sr-only">{{ label ? `${exact} ${label}` : exact }}</span>
  </span>
</template>
