<script lang="ts" setup>
import { toStringValue } from "../../../../../tailwind-components/app/utils/typeUtils";
import { useRoute } from "vue-router";
import { useHead } from "#app";
import Container from "../../../../../tailwind-components/app/components/Container.vue";
import PageHeader from "../../../../../tailwind-components/app/components/PageHeader.vue";
import BreadCrumbs from "../../../../../tailwind-components/app/components/BreadCrumbs.vue";
import CustomTooltip from "../../../../../tailwind-components/app/components/CustomTooltip.vue";
import ContentBasic from "../../../../../tailwind-components/app/components/content/ContentBasic.vue";
import LoadingContent from "../../../../../tailwind-components/app/components/LoadingContent.vue";
import DisplayCodeBlock from "../../../../../tailwind-components/app/components/display/CodeBlock.vue";
import { navigateTo } from "nuxt/app";
import Button from "../../../../../tailwind-components/app/components/Button.vue";
import {
  downloadShacl,
  getProcessData,
  runShacl,
} from "../../../util/shaclUtils";
import { isSuccess } from "../../../util/processUtils";

const route = useRoute();
const routeSchema = toStringValue(
  route.params.schema,
  "schema route parameter"
);

const routeShaclSet = toStringValue(
  route.params.shaclSet,
  "shaclSet route parameter"
);

useHead({
  title: `${routeShaclSet} - SHACL - ${routeSchema}  - Molgenis`,
});

const crumbs = [
  { url: `/${routeSchema}`, label: routeSchema },
  { url: `/${routeSchema}/shacl`, label: "shacl" },
  { url: "", label: routeShaclSet },
];

const processData = getProcessData(routeSchema, routeShaclSet);
if (processData.status === "UNKNOWN") runShacl(routeSchema, routeShaclSet);
</script>

<template>
  <Container>
    <PageHeader
      :title="`${routeShaclSet} validation of ${routeSchema}`"
      align="left"
    >
      <template #prefix>
        <BreadCrumbs align="left" :crumbs="crumbs" />
      </template>
      <template #title-prefix>
        <Button
          class="mr-4"
          type="filterWell"
          size="large"
          :iconOnly="true"
          icon="arrow-left"
          @click="navigateTo(`/${routeSchema}/shacl`)"
        />
      </template>
      <template #description>
        Validate the RDF API output for the complete schema.
        <CustomTooltip
          label=""
          content="Output is deemed valid if nodes adhere to the requirements or those nodes are not present."
        />
      </template>
    </PageHeader>
    <ContentBasic>
      <template #controls>
        <Button
          type="outline"
          size="small"
          label="run"
          icon="playArrow"
          :disabled="processData.status === 'RUNNING'"
          @click.prevent="runShacl(routeSchema, routeShaclSet)"
        />
        <Button
          type="outline"
          size="small"
          label="download"
          icon="download"
          :disabled="!isSuccess(processData.status)"
          @click.prevent="downloadShacl(routeSchema, routeShaclSet)"
        />
      </template>
      <LoadingContent
        :id="`shaclSet-${routeShaclSet}`"
        :status="processData.status"
        loading-text="Running validation (this might take a while)"
        :error-text="processData.error"
      >
        <DisplayCodeBlock :content="processData.output" />
      </LoadingContent>
    </ContentBasic>
  </Container>
</template>
