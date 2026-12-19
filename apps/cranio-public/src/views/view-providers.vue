<script setup lang="ts">
import { ref } from "vue";
import { withBasePath } from "metadata-utils";
// @ts-ignore
import { Page, PageHeader, PageSection, MessageBox } from "molgenis-viz";
import { ChevronRightIcon as LinkIcon } from "@heroicons/vue/24/outline";

import Breadcrumbs from "../components/breadcrumbs.vue";
import { getOrganisations } from "../../../metadata-utils/src/viz/getErnDashboardOrganisations.js";
import type { IOrganisations } from "../../../metadata-utils/src/viz/ErnDashboard";

interface IOrganisationsExtended extends IOrganisations {
  id: string;
}

const error = ref<Error>();
const providers = ref<IOrganisationsExtended[]>();

async function loadData() {
  const data = await getOrganisations("../api/graphql");
  providers.value = data
    .filter((row: IOrganisations) => row.hasSchema)
    .map((row: IOrganisations) => {
      const id = row.providerInformation
        ? row.providerInformation[0].providerIdentifier
        : row.name;
      return { id: id, ...row };
    })
    .sort((current: IOrganisations, next: IOrganisations) => {
      return current.name.localeCompare(next.name);
    });
}

loadData().catch((err: Error) => (error.value = err));
</script>

<template>
  <Page>
    <PageHeader
      class="ern-header"
      title="ERN CRANIO"
      subtitle="ERN for rare complex craniofacial anomalies and ear, nose and throat (ENT) disorders"
      imageSrc="img/banner-diagnoses.jpg"
    />
    <Breadcrumbs />
    <PageSection aria-labelledby="providers-list-title">
      <h2 id="providers-list-title">Providers</h2>
      <p>
        In the ERN Cranio registry, each Healthcare provider has their dashboard
        which provide an overview of the patients submitted to the registry. In
        the list below, you can view the dashboards that you have access to.
      </p>
    </PageSection>
    <PageSection class="bg-blue-050" :verticalPadding="2">
      <h2>View Providers</h2>
      <MessageBox type="error" v-if="error">
        <p>Unable to retrieve data {{ error }}</p>
      </MessageBox>
      <div class="provider-listings" v-else>
        <div
          v-for="provider in providers"
          class="provider"
          :data-provider-id="provider.id"
        >
          <div class="provider-data name">
            <h3>{{ provider.name }}</h3>
          </div>
          <div class="provider-data city">
            <p>{{ provider.city }}</p>
          </div>
          <div class="provider-data country">
            <p>{{ provider.country }}</p>
          </div>
          <div class="provider-data link">
            <a :href="withBasePath(`/${provider.schemaName}/`)">
              <span>View</span>
              <LinkIcon />
            </a>
          </div>
        </div>
      </div>
    </PageSection>
  </Page>
</template>

<style lang="css">
.provider-listings {
  --border-radius: 24pt;
  padding: 1em 0;
}

.provider-listings .provider {
  display: grid;
  justify-content: flex-start;
  align-items: center;
  grid-template-columns: repeat(2, 1fr);
  grid-template-areas:
    "name name"
    "city country"
    "link link";
  gap: 0.25em;
  background-color: white;
  border-radius: var(--border-radius);
  box-sizing: content-box;
  padding: 1em 1.5em;
  margin-bottom: 1.3em;
}

.provider-listings .provider:last-child {
  margin-bottom: 0;
}

.provider-listings .provider .provider-data {
  flex-grow: 1;
  font-size: 13pt;
}

.provider-listings .provider .provider-data p {
  margin-bottom: 0;
}

.provider-listings .provider .name {
  grid-area: name;
  word-break: break-word;
}

.provider-listings .provider .name h3 {
  font-size: 13pt;
  color: var(--blue-800);
}

.provider-listings .provider .city {
  grid-area: city;
  text-align: right;
}

.provider-listings .provider .country {
  grid-area: country;
}

.provider-listings .provider .link {
  grid-area: link;
}

.provider-listings .provider .link a {
  flex-grow: 1;
  display: block;
  text-align: center;
  border-radius: var(--border-radius);
  background-color: var(--cranio-primary);
  padding: 0.6em 0.2em;
  color: white;
  text-transform: uppercase;
  letter-spacing: 3px;
  font-weight: bold;
  font-size: 0.85rem;
  text-decoration: none;
}

.provider-listings .provider .link svg {
  margin-top: -2px;
  width: 12px;
  height: 12px;
}

.provider-listings .provider .link svg path {
  stroke-width: 5px;
}

@media (min-width: 636px) {
  .provider-listings .provider {
    grid-template-columns: 2fr 1fr 1fr 100px;
    grid-template-areas: "name city country link";
    gap: 0.2em;
  }

  .provider-listings .provider .name h3 {
    text-align: left;
  }

  .provider-listings .provider .city {
    text-align: center;
  }

  .provider-listings .provider .country {
    text-align: center;
  }
}
</style>
