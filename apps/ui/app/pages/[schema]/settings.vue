<script setup lang="ts">
import { assertString, definePageMeta } from "#imports";
import { useRoute } from "nuxt/app";
import { computed } from "vue";
import Container from "../../../../tailwind-components/app/components/Container.vue";
import ContentBlock from "../../../../tailwind-components/app/components/content/ContentBlock.vue";
import PageHeader from "../../../../tailwind-components/app/components/PageHeader.vue";
import Tab from "../../../../tailwind-components/app/components/Tab.vue";
import Members from "./settings/members.vue";

const route = useRoute();
const schema = route.params.schema;
assertString(schema, "schema route parameter");

const SETTINGS_TABS = [
  {
    id: "members",
    label: "Members",
    to: `/${schema}/settings/members`,
    title: "Member management",
    description: "",
  },
  {
    id: "advancedSettings",
    label: "Advanced Settings",
    to: `/${schema}/settings/advancedSettings`,
    title: "Settings management",
    description: "",
  },
] as const;

definePageMeta({
  middleware: "manager-only",
});

const sectionId = computed(() => route.path.split("/")[3]);

const activeSection = computed(
  () =>
    SETTINGS_TABS.find((section) => section.id === sectionId.value) ??
    SETTINGS_TABS[0]
);
</script>

<template>
  <Container>
    <PageHeader title="Settings" />
    <div
      class="flex mb-3 overflow-x-auto"
      role="tablist"
      aria-label="Settings sections"
    >
      <NuxtLink
        v-for="section in SETTINGS_TABS"
        :key="section.id"
        :to="section.to"
        custom
        v-slot="{ href, navigate }"
      >
        <Tab
          :id="`settings-section-${section.id}`"
          :href="href ?? undefined"
          :active="activeSection.id === section.id"
          aria-controls="settings-section-panel"
          @click="navigate"
        >
          {{ section.label }}
        </Tab>
      </NuxtLink>
    </div>
    <div
      id="settings-section-panel"
      role="tabpanel"
      :aria-labelledby="`settings-section-${activeSection.id}`"
    >
      <ContentBlock
        class="w-full"
        :title="activeSection.title"
        :description="activeSection.description"
      >
        <NuxtPage v-if="sectionId" />
        <Members v-else />
      </ContentBlock>
    </div>
  </Container>
</template>
