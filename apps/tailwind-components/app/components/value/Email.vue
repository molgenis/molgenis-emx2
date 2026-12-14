<script setup lang="ts">
import type { ColumnMetadata } from "../../../../metadata-utils/src/types";
defineProps<{
  metadata: ColumnMetadata;
  data?: string | null;
}>();
</script>

<template>
  <a class="underline" :href="`mailto:${data}`">{{ data }}</a>
</template>
