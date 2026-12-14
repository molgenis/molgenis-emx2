<script setup lang="ts">
import { useHead } from "nuxt/app";
import { useRoute, useRouter } from "#app/composables/router";
import { computed, onMounted, ref } from "vue";
import Container from "../../../../tailwind-components/app/components/Container.vue";
import CubePage from "../../../../tailwind-components/app/components/cube/CubePage.vue";
import Message from "../../../../tailwind-components/app/components/Message.vue";
import PageHeader from "../../../../tailwind-components/app/components/PageHeader.vue";
import fetchGraphql from "../../../../tailwind-components/app/composables/fetchGraphql";
import fetchMetadata from "../../../../tailwind-components/app/composables/fetchMetadata";
import {
  loadChildren,
  loadRootNodes,
  type INavigationNode,
} from "../../../../tailwind-components/app/utils/cube/dimensionNodes";
import type { ICubePanel } from "../../../../tailwind-components/types/cube";
import { decodePanels, encodePanels } from "../../util/cube";

const route = useRoute();
const router = useRouter();
const schema = String(route.params.schema);

useHead({ title: `Cube - ${schema} - Molgenis` });

const panels = computed<ICubePanel[]>({
  get: () => decodePanels(route.query.panels),
  set: (value) => {
    router.replace({
      query: { ...route.query, panels: encodePanels(value) },
    });
  },
});

const rootTables = ref<string[]>([]);
const error = ref<string | null>(null);

onMounted(async () => {
  try {
    const metadata = await fetchMetadata(schema);
    rootTables.value = metadata.tables
      .filter((table) => table.tableType === "DATA")
      .map((table) => table.id);
  } catch (reason) {
    console.error(`Could not load the tables of ${schema}`, reason);
    error.value = `Could not load the tables of ${schema}.`;
  }
});

const query = (text: string, signal: AbortSignal) =>
  fetchGraphql(schema, text, {}, { signal });
const loadRoot = (rootTableId: string) => loadRootNodes(schema, rootTableId);
const loadNodeChildren = (node: INavigationNode) => loadChildren(schema, node);
</script>

<template>
  <Container>
    <PageHeader title="Cube" align="left" />
    <Message v-if="error" id="cube-page-error" invalid>{{ error }}</Message>
    <ClientOnly>
      <CubePage
        v-model:panels="panels"
        :query="query"
        :rootTables="rootTables"
        :loadRoot="loadRoot"
        :loadChildren="loadNodeChildren"
      />
    </ClientOnly>
  </Container>
</template>
