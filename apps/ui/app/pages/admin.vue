<script setup lang="ts">
import { useRoute } from "nuxt/app";
import { computed } from "vue";
import Container from "../../../tailwind-components/app/components/Container.vue";
import ContentBlock from "../../../tailwind-components/app/components/content/ContentBlock.vue";
import PageHeader from "../../../tailwind-components/app/components/PageHeader.vue";
import Tabs from "../../../tailwind-components/app/components/Tabs.vue";
import { useSession } from "../../../tailwind-components/app/composables/useSession";
import { usePageAccess } from "../composables/usePageAccess";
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

const TABS = ADMIN_SECTIONS.map(({ id, label, to }) => ({ id, label, to }));

const route = useRoute();
const { isAdmin } = await useSession();
usePageAccess(isAdmin);

const activeSection = computed(
  () =>
    ADMIN_SECTIONS.find((section) => route.path.includes(section.id)) ??
    ADMIN_SECTIONS[0]
);
</script>

<template>
  <Container>
    <PageHeader title="Admin Tools" />
    <Tabs :active="activeSection.id" :tabs="TABS" label="Admin sections">
      <ContentBlock
        class="w-full"
        :title="activeSection.title"
        :description="activeSection.description"
      >
        <Users v-if="activeSection.id === 'users'" />
        <NuxtPage v-else />
      </ContentBlock>
    </Tabs>
  </Container>
</template>
