<script setup lang="ts">
import { computed } from "vue";
import { definePageMeta, useRoute } from "#imports";
import Container from "../../../tailwind-components/app/components/Container.vue";
import Tabs from "../../../tailwind-components/app/components/Tabs.vue";
import { useSelection } from "../composables/useSelection";

definePageMeta({
  layout: "lifelines",
  redirect: "/shop/catalogue",
});

const route = useRoute();
const selection = useSelection();

const tabs = computed(() => [
  { id: "catalogue", label: "Catalogue", to: "/shop/catalogue" },
  {
    id: "selection",
    label: `Selection (${Object.keys(selection.value).length})`,
    to: "/shop/selection",
  },
]);
const activeTab = computed(
  () =>
    tabs.value.find(({ to }) => route.path.startsWith(to))?.id ?? "catalogue"
);
</script>

<template>
  <Container wide class="py-7.5">
    <h1 class="mb-7.5 font-display text-heading-6xl text-title">
      Hello Lifelines
    </h1>
    <Tabs :active="activeTab" :tabs="tabs" label="Shop sections">
      <NuxtPage keepalive />
    </Tabs>
  </Container>
</template>
