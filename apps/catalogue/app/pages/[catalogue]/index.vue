<script setup lang="ts">
import {
  useRoute,
  useRuntimeConfig,
  useHead,
  useFetch,
  useAsyncData,
  createError,
} from "#app";
import { computed } from "vue";
import type { IOntologyRespItem } from "../../../interfaces/types";
import type { ISetting } from "../../../../metadata-utils/src/types";
import LayoutsLandingPage from "../../components/layouts/LandingPage.vue";
import LandingPrimary from "../../components/landing/Primary.vue";
import LandingSecondary from "../../components/landing/Secondary.vue";
import LandingCardPrimary from "../../components/landing/CardPrimary.vue";
import LandingCardSecondary from "../../components/landing/CardSecondary.vue";
import { fetchOntology } from "../../composables/fetchOntology";
import { pickMainSettings, toLandingCards } from "../../utils/landingCtas";
import PageHeader from "../../../../tailwind-components/app/components/PageHeader.vue";
import ShowMore from "../../../../tailwind-components/app/components/ShowMore.vue";

const route = useRoute();
const config = useRuntimeConfig();
const schema = config.public.schema as string;

const catalogueRouteParam = String(route.params.catalogue);

const scoped = route.params.catalogue !== "all";
const catalogue = scoped ? route.params.catalogue : undefined;

const cohortOnly = computed(() => {
  const routeSetting = route.query["cohort-only"] as string;
  return routeSetting == "true" || config.public.cohortOnly;
});

const query = `query CataloguePage($catalogueFilter:CataloguesFilter,$ownSettingsFilter:CatalogueSettingsFilter,$variablesFilter:VariablesFilter,$collectionsFilter:CollectionsFilter,$subpopulationsCollectionFilter:ResourcesFilter,$networkFilter:NetworksFilter){
        Catalogues(filter:$catalogueFilter) {
              id,
              acronym,
              name,
              description,
              logo {url}
       }
        OwnSettings: CatalogueSettings(filter:$ownSettingsFilter) {
          cta1 {name label definition}
          cta2 {name label definition}
          cta3 {name label definition}
        }
        MainSettings: CatalogueSettings(filter:{catalogue:{mainCatalogue:{equals:true}}}) {
          catalogue {id}
          cta1 {name label definition}
          cta2 {name label definition}
          cta3 {name label definition}
        }
        Variables_agg(filter:$variablesFilter) {
          count
        }
        Collections_agg(filter:$collectionsFilter) {
          count
          _sum {
            numberOfParticipants
            numberOfParticipantsWithSamples
          }
        }
        Networks_agg(filter:$networkFilter) {
          count
        }
        Design_groupBy: Collections_groupBy(filter:$collectionsFilter) {
          design{name}
          count
        }
        Type_groupBy: Collections_groupBy(filter:$collectionsFilter) { type{name} count }
        RwdType_groupBy: Collections_groupBy(filter:$collectionsFilter) { rwdType{name} count }
        Subpopulations_agg(filter:{resource: $subpopulationsCollectionFilter}) {
          count
        }
        _settings (keys: [
          "NOTICE_SETTING_KEY"
          "CATALOGUE_LANDING_TITLE"
          "CATALOGUE_LANDING_DESCRIPTION"
          "CATALOGUE_LANDING_PARTICIPANTS_LABEL"
          "CATALOGUE_LANDING_PARTICIPANTS_TEXT"
          "CATALOGUE_LANDING_SAMPLES_LABEL"
          "CATALOGUE_LANDING_SAMPLES_TEXT"
          "CATALOGUE_LANDING_DESIGN_LABEL"
          "CATALOGUE_LANDING_DESIGN_TEXT"
          "CATALOGUE_LANDING_SUBPOPULATIONS_LABEL"
          "CATALOGUE_LANDING_SUBPOPULATIONS_TEXT"
          "CATALOGUE_ALL_ADDITIONAL_HTML"
        ]){
          key
          value
        }
      }`;

const ownSettingsFilter = scoped
  ? { catalogue: { id: { equals: catalogueRouteParam } } }
  : undefined;

const catalogueFilter = scoped
  ? { id: { equals: catalogueRouteParam } }
  : undefined;

const collectionsFilter = scoped
  ? {
      _or: [
        { partOfNetworks: { id: { equals: catalogueRouteParam } } },
        {
          partOfNetworks: {
            parentNetworks: { id: { equals: catalogueRouteParam } },
          },
        },
      ],
    }
  : undefined;

const networkFilter = scoped
  ? {
      _or: [
        { parentNetworks: { id: { equals: catalogueRouteParam } } },
        {
          parentNetworks: {
            parentNetworks: { id: { equals: catalogueRouteParam } },
          },
        },
      ],
    }
  : undefined;

const { data, error } = await useFetch(`/${schema}/graphql`, {
  method: "POST",
  key: `lading-page-${catalogueRouteParam}`,
  body: {
    query,
    variables: {
      catalogueFilter,
      ownSettingsFilter,
      collectionsFilter,
      subpopulationsCollectionFilter: scoped
        ? {
            _or: [
              { partOfNetworks: { id: { equals: catalogueRouteParam } } },
              {
                partOfNetworks: {
                  parentNetworks: { id: { equals: catalogueRouteParam } },
                },
              },
            ],
          }
        : undefined,
      networkFilter,
      variablesFilter: scoped
        ? {
            _or: [
              { resource: { id: { equals: catalogueRouteParam } } },
              {
                resource: {
                  parentNetworks: { id: { equals: catalogueRouteParam } },
                },
              },
              {
                reusedInResources: {
                  _or: [
                    { resource: { id: { equals: catalogueRouteParam } } },
                    {
                      resource: {
                        parentNetworks: {
                          id: { equals: catalogueRouteParam },
                        },
                      },
                    },
                  ],
                },
              },
            ],
          }
        : {
            resource: {
              _or: [
                { mg_tableclass: { equals: `${schema}.Networks` } },
                { mg_tableclass: { equals: `${schema}.Catalogues` } },
              ],
            },
          },
    },
  },
});

if (error.value) {
  console.error("Error on landing-page data fetch", error.value);
  throw new Error("Error on landing-page data fetch");
}

function percentageLongitudinal(
  subpopulationsGroupBy: { count: number; design: { name: string } }[],
  total: number
) {
  const nLongitudinal = subpopulationsGroupBy.reduce(
    (accum, group) =>
      group?.design?.name === "Longitudinal" ? accum + group.count : accum,
    0
  );

  return Math.round((nLongitudinal / total) * 100);
}

function getSettingValue(settingKey: string, settings: ISetting[]) {
  return settings.find((setting: { key: string; value: string }) => {
    return setting.key === settingKey;
  })?.value;
}

const settings = computed(() => {
  return data.value.data._settings;
});

const network = computed(() => {
  const catalogues = data.value.data?.Catalogues;
  if (scoped && (!catalogues || catalogues.length === 0)) {
    throw createError({
      status: 404,
      statusMessage: 'Catalogue "' + catalogueRouteParam + '" Not Found.',
    });
  }
  return catalogues?.[0];
});

const title = computed(() => {
  if (scoped) {
    return (network.value?.name || catalogue) as string;
  } else if (getSettingValue("CATALOGUE_LANDING_TITLE", settings.value)) {
    return getSettingValue("CATALOGUE_LANDING_TITLE", settings.value) as string;
  } else {
    return "Browse all catalogue contents";
  }
});

const description = computed(() => {
  if (getSettingValue("CATALOGUE_LANDING_DESCRIPTION", settings.value)) {
    return getSettingValue("CATALOGUE_LANDING_DESCRIPTION", settings.value);
  } else if (scoped && network.value?.description) {
    return network.value?.description;
  } else {
    return "Select one of the content categories listed below.";
  }
});

useHead({
  title: scoped ? `${network.value?.name || catalogue} Catalogue` : "Catalogue",
  meta: [
    {
      name: "description",
      content: scoped ? network.value?.description : description.value,
    },
  ],
});

function loadOntologyTerms(tableId: string): Promise<IOntologyRespItem[]> {
  return fetchOntology(tableId)
    .then((resp) => resp.data[tableId] ?? [])
    .catch((e) => {
      console.error(`Error on ${tableId} fetch`, e);
      return [];
    });
}

const { data: ontologyTerms } = await useAsyncData<
  [IOntologyRespItem[], IOntologyRespItem[], IOntologyRespItem[]]
>("landing-cta-ontologies", () =>
  Promise.all([
    loadOntologyTerms("ResourceTypes"),
    loadOntologyTerms("RWDTypes"),
    loadOntologyTerms("CatalogueCTAs"),
  ])
);
const [resourceTypes, rwdTypes, ctaTerms] = ontologyTerms.value ?? [[], [], []];

const countsByName = (
  groups: { count: number; [column: string]: unknown }[] | undefined,
  column: string
): Record<string, number> =>
  Object.fromEntries(
    (groups ?? []).map((group) => [
      (group[column] as { name: string } | undefined)?.name,
      group.count,
    ])
  );

const landingCards = computed(() =>
  toLandingCards({
    catalogueId: catalogueRouteParam,
    own: data.value.data?.OwnSettings?.[0],
    main: pickMainSettings(data.value.data?.MainSettings ?? []),
    resourceTypes,
    rwdTypes,
    ctaTerms,
    counts: {
      collections: data.value.data?.Collections_agg?.count ?? 0,
      networks: data.value.data?.Networks_agg?.count ?? 0,
      variables: data.value.data?.Variables_agg?.count ?? 0,
      byType: countsByName(data.value.data?.Type_groupBy, "type"),
      byRwdType: countsByName(data.value.data?.RwdType_groupBy, "rwdType"),
    },
    singleMode: !!cohortOnly.value,
  })
);

const aboutLink = `/${catalogueRouteParam}/networks/${catalogueRouteParam}`;
</script>

<template>
  <LayoutsLandingPage>
    <PageHeader class="mx-auto lg:w-7/12 text-center" :title="title">
      <template v-if="scoped" v-slot:description>
        <ShowMore>
          Welcome to the catalogue of
          <NuxtLink class="underline hover:bg-link-hover" :to="aboutLink">{{
            network.id
          }}</NuxtLink
          >{{ network.id && network.name ? ": " : "" }}{{ network.name }}.
          {{ description }}.
        </ShowMore>
      </template>
      <template v-else v-slot:description>
        <ShowMore>{{ description }}</ShowMore>
      </template>
    </PageHeader>
    <LandingPrimary>
      <template v-for="(card, index) in landingCards" :key="index">
        <LandingCardPrimary
          v-if="card.kind === 'link'"
          :image="card.image"
          :title="card.title"
          :description="card.description"
          :callToAction="card.callToAction"
          :count="card.count"
          :link="card.link"
          :isExternalLink="card.external"
          :openLinkInNewTab="card.external"
        />
        <p
          v-else
          class="text-invalid md:flex-1 md:basis-0 md:min-w-0 max-w-sm text-center"
        >
          {{ card.message }}
        </p>
      </template>
    </LandingPrimary>

    <div
      v-if="getSettingValue('CATALOGUE_ALL_ADDITIONAL_HTML', settings)"
      v-html="getSettingValue('CATALOGUE_ALL_ADDITIONAL_HTML', settings)"
    />

    <LandingSecondary>
      <LandingCardSecondary
        icon="people"
        v-if="data.data.Collections_agg?._sum?.numberOfParticipants"
      >
        <b>
          {{
            new Intl.NumberFormat("en-GB").format(
              data.data.Collections_agg?._sum?.numberOfParticipants
            )
          }}
          {{
            getSettingValue("CATALOGUE_LANDING_PARTICIPANTS_LABEL", settings) ||
            "Participants"
          }}
        </b>
        <br />{{
          getSettingValue("CATALOGUE_LANDING_PARTICIPANTS_TEXT", settings) ||
          "The cumulative number of participants"
        }}
      </LandingCardSecondary>

      <LandingCardSecondary
        icon="colorize"
        v-if="data.data.Collections_agg?._sum?.numberOfParticipantsWithSamples"
      >
        <b
          >{{
            new Intl.NumberFormat("en-GB").format(
              data.data.Collections_agg?._sum?.numberOfParticipantsWithSamples
            )
          }}
          {{
            getSettingValue("CATALOGUE_LANDING_SAMPLES_LABEL", settings) ||
            "Samples"
          }}</b
        >
        <br />{{
          getSettingValue("CATALOGUE_LANDING_SAMPLES_TEXT", settings) ||
          "The cumulative number of participants with samples"
        }}
      </LandingCardSecondary>

      <LandingCardSecondary
        icon="schedule"
        v-if="data.data.Design_groupBy && data.data.Collections_agg"
      >
        <b
          >{{
            getSettingValue("CATALOGUE_LANDING_DESIGN_LABEL", settings) ||
            "Longitudinal"
          }}
          {{
            percentageLongitudinal(
              data.data.Design_groupBy,
              data.data.Collections_agg.count
            )
          }}%</b
        ><br />{{
          getSettingValue("CATALOGUE_LANDING_DESIGN_TEXT", settings) ||
          "Percentage of longitudinal datasets"
        }}
      </LandingCardSecondary>

      <LandingCardSecondary
        icon="viewTable"
        v-if="data.data.Subpopulations_agg"
      >
        <b>
          {{ data.data.Subpopulations_agg.count }}
          {{
            getSettingValue(
              "CATALOGUE_LANDING_SUBPOPULATIONS_LABEL",
              settings
            ) || "Subpopulations"
          }}
        </b>
        <br />
        {{
          getSettingValue("CATALOGUE_LANDING_SUBPOPULATIONS_TEXT", settings) ||
          "The total number of subpopulations included"
        }}
      </LandingCardSecondary>
    </LandingSecondary>
  </LayoutsLandingPage>
</template>
