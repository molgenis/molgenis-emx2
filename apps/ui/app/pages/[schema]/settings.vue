<script setup lang="ts">
import { assertString } from "#imports";
import { useRoute } from "nuxt/app";
import { computed } from "vue";
import Container from "../../../../tailwind-components/app/components/Container.vue";
import ContentBlock from "../../../../tailwind-components/app/components/content/ContentBlock.vue";
import PageHeader from "../../../../tailwind-components/app/components/PageHeader.vue";
import Tabs from "../../../../tailwind-components/app/components/Tabs.vue";
import { useSchemaPermissions } from "../../../../tailwind-components/app/composables/useSchemaPermissions";
import { usePageAccess } from "../../composables/usePageAccess";
import Members from "./settings/members.vue";

const route = useRoute();
const schema = route.params.schema;
assertString(schema, "schema route parameter");

const { canManage, error, refresh } = await useSchemaPermissions(schema);
// the cached roles can still be those of the previous user right after signing in
await refresh({ dedupe: "cancel" });
usePageAccess(canManage, error);

const SETTINGS_SECTIONS = [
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

const TABS = SETTINGS_SECTIONS.map(({ id, label, to }) => ({ id, label, to }));

const sectionId = computed(() => route.path.split("/")[3]);

const activeSection = computed(
  () =>
    SETTINGS_SECTIONS.find((section) => section.id === sectionId.value) ??
    SETTINGS_SECTIONS[0]
);
</script>

<template>
  <Container>
    <PageHeader title="Settings" />
    <Tabs :active="activeSection.id" :tabs="TABS" label="Settings sections">
      <ContentBlock
        class="w-full"
        :title="activeSection.title"
        :description="activeSection.description"
      >
        <NuxtPage v-if="sectionId" />
        <Members v-else />
      </ContentBlock>
    </Tabs>
  </Container>
</template>
