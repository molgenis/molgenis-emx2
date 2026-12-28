<script setup lang="ts">
import { definePageMeta } from "#imports";
import { useRoute } from "nuxt/app";
import { computed } from "vue";
import Container from "../../../tailwind-components/app/components/Container.vue";
import ContentBlock from "../../../tailwind-components/app/components/content/ContentBlock.vue";
import PageHeader from "../../../tailwind-components/app/components/PageHeader.vue";
import Tab from "../../../tailwind-components/app/components/Tab.vue";
import Users from "./admin/users.vue";

const ADMIN_SECTIONS = [
  {
    id: "users",
    label: "Users",
    to: "/admin/users",
    title: "User management",
    description: "",
  },
  {
    id: "roles",
    label: "Roles",
    to: "/admin/roles",
    title: "Role management",
    description: "",
  },
  {
    id: "settings",
    label: "Settings",
    to: "/admin/settings",
    title: "Settings management",
    description: "",
  },
] as const;

definePageMeta({
  middleware: "admin-only",
});

const route = useRoute();

const activeSection = computed(
  () =>
    ADMIN_SECTIONS.find((section) => route.path.includes(section.id)) ??
    ADMIN_SECTIONS[0]
);
</script>

<template>
  <Container>
    <PageHeader title="Admin Tools" />
    <div
      class="flex mb-3 overflow-x-auto"
      role="tablist"
      aria-label="Admin sections"
    >
      <NuxtLink
        v-for="section in ADMIN_SECTIONS"
        :key="section.id"
        :to="section.to"
        custom
        v-slot="{ href, navigate }"
      >
        <Tab
          :id="`admin-section-${section.id}`"
          :href="href ?? undefined"
          :active="activeSection.id === section.id"
          aria-controls="admin-section-panel"
          @click="navigate"
        >
          {{ section.label }}
        </Tab>
      </NuxtLink>
    </div>
    <div
      id="admin-section-panel"
      role="tabpanel"
      :aria-labelledby="`admin-section-${activeSection.id}`"
    >
      <ContentBlock
        class="w-full"
        :title="activeSection.title"
        :description="activeSection.description"
      >
        <Users v-if="activeSection.id === 'users'" />
        <NuxtPage v-else />
      </ContentBlock>
    </div>
  </Container>
</template>
