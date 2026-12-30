<script setup lang="ts">
import { assertString } from "#imports";
import { useHead, useRoute } from "nuxt/app";
import { computed } from "vue";
import Container from "../../../../tailwind-components/app/components/Container.vue";
import ContentBlock from "../../../../tailwind-components/app/components/content/ContentBlock.vue";
import PageHeader from "../../../../tailwind-components/app/components/PageHeader.vue";
import Tabs from "../../../../tailwind-components/app/components/Tabs.vue";
import { useSession } from "../../../../tailwind-components/app/composables/useSession";
import { usePageAccess } from "../../composables/usePageAccess";
import Scripts from "./tasks/scripts.vue";

const route = useRoute();
const schema = route.params.schema;
assertString(schema, "schema route parameter");

useHead({ title: `Jobs & Scripts - ${schema} - Molgenis` });

const { isAdmin } = await useSession();
usePageAccess(isAdmin);

const TASKS_SECTIONS = [
  {
    id: "scripts",
    label: "Scripts",
    to: `/${schema}/tasks/scripts`,
    title: "Manage scripts",
  },
  {
    id: "jobs",
    label: "Jobs",
    to: `/${schema}/tasks/jobs`,
    title: "View jobs",
  },
] as const;

const TABS = TASKS_SECTIONS.map(({ id, label, to }) => ({ id, label, to }));

const sectionId = computed(() => route.path.split("/")[3]);

const activeSection = computed(
  () =>
    TASKS_SECTIONS.find((section) => section.id === sectionId.value) ??
    TASKS_SECTIONS[0]
);
</script>

<template>
  <Container>
    <PageHeader title="Jobs & Scripts" />
    <Tabs :active="activeSection.id" :tabs="TABS" label="Jobs and scripts">
      <ContentBlock class="w-full" :title="activeSection.title">
        <NuxtPage v-if="sectionId" />
        <Scripts v-else />
      </ContentBlock>
    </Tabs>
  </Container>
</template>
