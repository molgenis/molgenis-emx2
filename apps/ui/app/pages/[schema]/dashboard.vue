<script setup lang="ts">
import { useHead } from "nuxt/app";
import { useRoute, useRouter } from "#app/composables/router";
import { computed, onMounted, ref } from "vue";
import Container from "../../../../tailwind-components/app/components/Container.vue";
import DashboardSaved from "../../../../tailwind-components/app/components/dashboard/DashboardSaved.vue";
import DashboardPage from "../../../../tailwind-components/app/components/dashboard/DashboardPage.vue";
import Message from "../../../../tailwind-components/app/components/Message.vue";
import PageHeader from "../../../../tailwind-components/app/components/PageHeader.vue";
import fetchGraphql from "../../../../tailwind-components/app/composables/fetchGraphql";
import fetchMetadata from "../../../../tailwind-components/app/composables/fetchMetadata";
import { useSchemaPermissions } from "../../../../tailwind-components/app/composables/useSchemaPermissions";
import {
  loadDimensionPaths,
  loadFields,
} from "../../../../tailwind-components/app/utils/dashboard/dimensionNodes";
import type { IColumn } from "../../../../metadata-utils/src/types";
import type { DashboardState } from "../../../../tailwind-components/types/dashboard";
import { useDashboards } from "../../composables/useDashboards";
import {
  dashboardTableLink,
  decodeState,
  encodeState,
} from "../../util/dashboard";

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

const rootTables = ref<{ id: string; label: string }[]>([]);
const error = ref<string | null>(null);

onMounted(async () => {
  load();
  try {
    const metadata = await fetchMetadata(schema);
    rootTables.value = metadata.tables
      .filter((table) => table.tableType === "DATA")
      .map((table) => ({ id: table.id, label: table.label ?? table.id }));
  } catch (reason) {
    console.error(`Could not load the tables of ${schema}`, reason);
    error.value = `Could not load the tables of ${schema}.`;
  }
});

const query = (text: string, signal: AbortSignal) =>
  fetchGraphql(schema, text, {}, { signal });
const loadPaths = (rootTableId: string) =>
  loadDimensionPaths(schema, rootTableId);
const fieldsOf = (rootTableId: string, trail: IColumn[]) =>
  loadFields(schema, rootTableId, trail);
const tableLink = (tableId: string, schemaId?: string) =>
  dashboardTableLink(schema, tableId, schemaId);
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
        :loadFields="bar.canManage ? fieldsOf : undefined"
        :tableLink="tableLink"
      >
        <template #dashboards>
          <DashboardSaved v-bind="bar" />
        </template>
      </DashboardPage>
    </ClientOnly>
  </Container>
</template>
