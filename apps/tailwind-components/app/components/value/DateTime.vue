<script setup lang="ts">
import type { ColumnMetadata } from "../../../../metadata-utils/src/types";
defineProps<{
  metadata: ColumnMetadata;
  data?: string | null;
}>();
</script>

<template>
  <span class="whitespace-nowrap">{{ data }}</span>
</template>
