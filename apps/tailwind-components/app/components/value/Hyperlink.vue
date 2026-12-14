<script setup lang="ts">
import type { ColumnMetadata } from "../../../../metadata-utils/src/types";
import BaseIcon from "../BaseIcon.vue";
defineProps<{
  metadata: ColumnMetadata;
  data?: string | null;
}>();
</script>

<template>
  <span class="break-words text-link">
    <BaseIcon name="external-link" class="inline mr-2" />
    <a class="underline" target="_blank" :href="data ?? undefined">{{
      data
    }}</a>
  </span>
</template>
