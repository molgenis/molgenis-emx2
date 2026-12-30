<script setup lang="ts">
import { useHead } from "nuxt/app";
import { useRoute, useRouter } from "#app/composables/router";
import { computed, onMounted } from "vue";
import Container from "../../../../tailwind-components/app/components/Container.vue";
import DashboardSaved from "../../../../tailwind-components/app/components/dashboard/DashboardSaved.vue";
import DashboardPage from "../../../../tailwind-components/app/components/dashboard/DashboardPage.vue";
import Message from "../../../../tailwind-components/app/components/Message.vue";
import PageHeader from "../../../../tailwind-components/app/components/PageHeader.vue";
import { useDashboardSource } from "../../../../tailwind-components/app/composables/useDashboardSource";
import {
  decodeState,
  encodeState,
} from "../../../../tailwind-components/app/utils/dashboard/urlState";
import { useSchemaPermissions } from "../../../../tailwind-components/app/composables/useSchemaPermissions";
import type { DashboardState } from "../../../../tailwind-components/types/dashboard";
import { useDashboards } from "../../composables/useDashboards";

const route = useRoute();
const router = useRouter();
const schema = String(route.params.schema);

useHead({ title: `Dashboard - ${schema} - Molgenis` });

const state = computed<DashboardState>({
  get: () => decodeState(route.query),
  set: (value) => {
    router.replace({ query: encodeState(route.query, value) });
  },
});

const { admin, roles, schemaRoleNames } = await useSchemaPermissions(schema);
const { bar, load } = useDashboards(schema, state, {
  admin,
  roles,
  schemaRoles: schemaRoleNames,
});

const { rootTables, error, query, loadPaths, tableLink } = useDashboardSource(
  () => schema
);

onMounted(load);
</script>

<template>
  <Container>
    <PageHeader title="Dashboard" align="left" />
    <Message v-if="error" id="dashboard-page-error" invalid>{{
      error
    }}</Message>
    <ClientOnly>
      <DashboardPage
        v-model="state"
        :query="query"
        :rootTables="rootTables"
        :loadPaths="loadPaths"
        :tableLink="tableLink"
      >
        <template #dashboards>
          <DashboardSaved v-bind="bar" />
        </template>
      </DashboardPage>
    </ClientOnly>
  </Container>
</template>
