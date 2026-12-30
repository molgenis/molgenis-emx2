<script setup lang="ts">
import { assertString } from "#imports";
import { useRoute } from "nuxt/app";
import MembersTable from "../../../components/MembersTable.vue";

const schema = useRoute().params.schema;
assertString(schema, "schema route parameter");
</script>

<template>
  <MembersTable :schemaId="schema" />
</template>
