<script lang="ts" setup>
import { toStringValue } from "../../../../../../tailwind-components/app/utils/typeUtils";
import { computed, ref } from "vue";
import { useRoute } from "vue-router";
import { useHead } from "#app";

import Container from "../../../../../../tailwind-components/app/components/Container.vue";
import BreadCrumbs from "../../../../../../tailwind-components/app/components/BreadCrumbs.vue";
import ConfigurablePage from "../../../../../../tailwind-components/app/components/cms/ConfigurablePage.vue";
import { getPage } from "../../../../../../tailwind-components/app/utils/cms";

import { useSchemaPermissions } from "../../../../../../tailwind-components/app/composables/useSchemaPermissions";
import { useSession } from "../../../../../../tailwind-components/app/composables/useSession";

import type { Crumb } from "../../../../../../tailwind-components/types/types";
import type { ITableMetaData } from "../../../../../../metadata-utils/src";
import type { IConfigurablePages } from "../../../../../../tailwind-components/types/cms";

const route = useRoute();
const schema = toStringValue(route.params.schema, "schema route parameter");
const page = route.params.page as string;

useHead({ title: `Edit - ${page} - Pages - ${schema} - Molgenis` });

const pageData = ref(await getPage(schema as string, page));

const crumbs: Crumb[] = [
  { label: schema as string, url: `/${schema}` },
  { label: "Pages", url: `/${schema}/pages` },
  { label: page as string, url: `/${schema}/pages/${page}` },
  { label: "edit", url: "" },
];

const { isAdmin } = await useSession();
const { hasRole } = await useSchemaPermissions(schema);
const enableEditing = computed(() => {
  return hasRole("Manager") || isAdmin.value;
});

async function updatePage() {
  const updatedPageData = await getPage(schema as string, page);
  pageData.value.page = updatedPageData.page;
  pageData.value.metadata = updatedPageData.metadata;
  return updatedPageData;
}
</script>

<template>
  <Container>
    <bread-crumbs align="left" :crumbs="crumbs" class="my-5" />
  </Container>
  <ConfigurablePage
    :content="pageData.page as IConfigurablePages"
    :metadata="pageData.metadata as ITableMetaData[]"
    :is-editable="enableEditing"
    :schema="schema || ''"
    @updatePage="updatePage"
    :route="route"
  />
</template>
