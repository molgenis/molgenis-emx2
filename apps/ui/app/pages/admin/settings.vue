<script setup lang="ts">
import { definePageMeta } from "#imports";
import SettingsTable from "../../components/SettingsTable.vue";

definePageMeta({
  middleware: "admin-only",
});
</script>

<template>
  <SettingsTable />
</template>
