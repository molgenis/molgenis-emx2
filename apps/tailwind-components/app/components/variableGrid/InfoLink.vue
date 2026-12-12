<script setup lang="ts">
import BaseIcon from "../BaseIcon.vue";

defineProps<{
  href: string;
  label: string;
}>();
</script>

<template>
  <a
    :href="href"
    target="_blank"
    rel="noopener noreferrer"
    class="inline-flex shrink-0 items-center rounded-full text-search-filter-action hover:underline focus-visible:outline focus-visible:outline-2"
  >
    <BaseIcon name="info" :width="18" />
    <span class="sr-only">{{ label }} (opens in a new tab)</span>
  </a>
</template>
