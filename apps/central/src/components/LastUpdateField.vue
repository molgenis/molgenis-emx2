<template>
  <span>
    <a :href="withBasePath(`/${lastUpdate.schemaName}/settings/#/changelog`)">
      {{ timeStamp }} ({{ lastUpdate.tableName }})
    </a>
  </span>
</template>

<script setup lang="ts">
import { computed } from "vue";
import { withBasePath } from "molgenis-components";

const props = defineProps<{
  lastUpdate: {
    stamp: string;
    tableName: string;
    schemaName: string;
    userId: string;
    operation: string;
  };
}>();

const timeStamp = computed(() => {
  return new Date(props.lastUpdate.stamp).toLocaleDateString();
});
</script>
