<script setup lang="ts">
import { assertString } from "#imports";
import { useRoute } from "nuxt/app";
import SettingsTable from "../../../components/SettingsTable.vue";

const schema = useRoute().params.schema;
assertString(schema, "schema route parameter");
</script>

<template>
  <SettingsTable :schemaId="schema" />
</template>
