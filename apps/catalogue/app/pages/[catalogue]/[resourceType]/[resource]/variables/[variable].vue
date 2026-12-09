<script setup lang="ts">
import variableQuery from "../../../../../gql/variable";
import type {
  IVariables,
  IVariableMappings,
} from "../../../../../../interfaces/catalogue";
import { buildFilterFromKeysObject } from "metadata-utils";
import { useRoute } from "#app/composables/router";
import { moduleToString } from "#imports";
import { createError, useFetch, useHead } from "#app";
import HarmonisationListPerVariable from "../../../../../components/harmonisation/HarmonisationListPerVariable.vue";
import HarmonisationGridPerVariable from "../../../../../components/harmonisation/HarmonisationGridPerVariable.vue";
import HarmonisationVariableDetails from "../../../../../components/harmonisation/VariableDetails.vue";
import ContentBlock from "../../../../../../../tailwind-components/app/components/content/ContentBlock.vue";
import ContentBlocks from "../../../../../../../tailwind-components/app/components/content/ContentBlocks.vue";
import LayoutsDetailPage from "../../../../../components/layouts/DetailPage.vue";
import PageHeader from "../../../../../../../tailwind-components/app/components/PageHeader.vue";
import BreadCrumbs from "../../../../../../../tailwind-components/app/components/BreadCrumbs.vue";
import SideNavigation from "../../../../../components/SideNavigation.vue";
import CatalogueItemList from "../../../../../components/CatalogueItemList.vue";

import {
  useQueryParams,
  calcIndividualVariableHarmonisationStatus,
} from "#imports";
import { computed, reactive } from "vue";
import type { Crumb } from "../../../../../../../tailwind-components/types/types";
import { useCatalogueSchema } from "../../../../../composables/useCatalogueSchema";
const route = useRoute();
const schema = useCatalogueSchema();

const query = moduleToString(variableQuery);
const scoped = route.params.catalogue !== "all";
const catalogueRouteParam = route.params.catalogue as string;
const { key } = useQueryParams();
const variableFilter = buildFilterFromKeysObject(key);
const resourceFilter = scoped
  ? {
      _or: [
        { resources: { equals: [{ id: catalogueRouteParam }] } },
        {
          resources: {
            partOfResources: { id: { equals: catalogueRouteParam } },
          },
        },
      ],
    }
  : {};

type VariableDetailsWithMappingAndRepeats = IVariables &
  IVariableMappings & { nRepeats: number };

const { data, error } = await useFetch(`/${schema}/graphql`, {
  method: "POST",
  body: { query, variables: { variableFilter, resourceFilter } },
});

if (error.value) {
  const errorBody = error.value.data as
    | { errors?: { message: string }[] }
    | undefined;
  throw createError({
    status: error.value.statusCode || 500,
    message:
      errorBody?.errors?.[0]?.message ||
      error.value.message ||
      "An error occurred while fetching the variable.",
    fatal: true,
  });
}

if (!data.value?.data?.Variables?.length) {
  throw createError({
    status: 404,
    message: `Variable "${route.params.variable}" not found.`,
    fatal: true,
  });
}

const variable = computed(() => data.value.data.Variables[0]);
const resources = computed(() => data.value.data.Resources as { id: string }[]);
const isRepeating = computed(() => variable.value.repeatUnit?.name);

const crumbs: Crumb[] = [
  {
    label: route.params.catalogue as string,
    url: `/${route.params.catalogue}`,
  },
  {
    label: route.params.resourceType as string,
    url: `/${route.params.catalogue}/${route.params.resourceType}`,
  },
  {
    label: route.params.resource as string,
    url: `/${route.params.catalogue}/${route.params.resourceType}/${route.params.resource}#Variables`,
  },
  {
    label: "Variables",
    url: "",
  },
  {
    label: variable.value?.name,
    url: "",
  },
];

const resourcesWithMapping = computed(() => {
  if (!resources.value) return [];
  return resources.value
    .map((resource) => {
      const status = calcIndividualVariableHarmonisationStatus(variable.value, [
        resource,
      ])[0];
      return {
        resource,
        status,
      };
    })
    .filter(({ status }) =>
      Array.isArray(status)
        ? status.filter((s) => s !== "unmapped").length
        : status !== "unmapped"
    );
});

let tocItems = reactive([{ label: "Definition", id: "definition" }]);

if (resourcesWithMapping.value.length > 0) {
  tocItems.push({
    label: "Harmonisation status per source",
    id: "harmonisation-per-source",
  });
  tocItems.push({
    label: "Harmonisation details per source",
    id: "harmonisation-details-per-source",
  });
}

const titlePrefix =
  route.params.catalogue === "all" ? "" : route.params.catalogue + " ";
useHead({
  title: titlePrefix + variable.value.name,
  meta: [
    {
      name: "description",
      content: variable.value.description,
    },
  ],
});
</script>

<template>
  <LayoutsDetailPage>
    <template #header>
      <PageHeader
        id="page-header"
        :title="variable?.name"
        :description="variable?.label"
      >
        <template #prefix>
          <BreadCrumbs :crumbs="crumbs" />
        </template>
        <!-- <template #title-suffix>
          <IconButton icon="star" label="Favorite" />
        </template> -->
      </PageHeader>
    </template>
    <template v-if="tocItems.length > 1" #side>
      <SideNavigation
        :title="variable?.name"
        :items="tocItems"
        header-target="#page-header"
      />
    </template>
    <template #main>
      <ContentBlocks v-if="variable">
        <ContentBlock id="definition" title="Definition">
          <CatalogueItemList
            :items="[
              {
                label: 'Unit',
                content: variable?.unit?.name,
              },
              {
                label: 'Format',
                content: variable?.format,
              },
              {
                label: 'Repeated for',
                content: variable?.repeatUnit?.name
                  ? variable?.repeatUnit?.name +
                    ' ' +
                    variable?.repeatMin +
                    '-' +
                    variable?.repeatMax
                  : undefined,
              },
              {
                label: 'Description',
                content: variable?.description,
              },
              {
                label: 'Table',
                content: variable?.table?.name,
              },
            ]"
          >
          </CatalogueItemList>
        </ContentBlock>

        <ContentBlock
          v-if="resourcesWithMapping.length > 0"
          id="harmonisation-per-source"
          title="Harmonisation status per source"
        >
          <HarmonisationGridPerVariable
            v-if="isRepeating"
            :variable="variable"
          />
          <HarmonisationListPerVariable v-else :mappings="variable.mappings" />
        </ContentBlock>

        <ContentBlock
          v-if="resourcesWithMapping.length > 0"
          id="harmonisation-details-per-cohort"
          title="Harmonisation details per source"
          description="Select a data source to see the details of the harmonisation"
        >
          <HarmonisationVariableDetails :variable="variable" />
        </ContentBlock>
      </ContentBlocks>
    </template>
  </LayoutsDetailPage>
</template>
