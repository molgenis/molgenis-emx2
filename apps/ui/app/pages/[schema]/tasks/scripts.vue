<script setup lang="ts">
import { assertString } from "#imports";
import { useRoute } from "nuxt/app";
import ScriptsTable from "../../../components/ScriptsTable.vue";

const schema = useRoute().params.schema;
assertString(schema, "schema route parameter");
</script>

<template>
  <ScriptsTable :jobsPath="`/${schema}/tasks/jobs`" />
</template>
