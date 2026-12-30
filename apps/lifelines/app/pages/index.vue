<script setup lang="ts">
import { computed, ref } from "vue";
import { useFetch, useRuntimeConfig } from "#app";
import Container from "../../../tailwind-components/app/components/Container.vue";
import Message from "../../../tailwind-components/app/components/Message.vue";
import type {
  IAgeGroup,
  IAssessment,
  IGender,
  ISection,
  ISubsection,
} from "../../interfaces/generated/lifelines";
import ParticipantFilterForm from "../components/ParticipantFilterForm.vue";
import SectionList from "../components/SectionList.vue";
import VariableGrid from "../components/VariableGrid.vue";
import { groupBySection } from "../utils/groupBySection";
import {
  emptyParticipantFilters,
  type ParticipantFilters,
} from "../utils/participantFilters";

interface CatalogueResponse {
  data: {
    AgeGroup?: Pick<IAgeGroup, "name" | "label">[];
    Assessment?: Pick<IAssessment, "id" | "name">[];
    Gender?: Pick<IGender, "name" | "label">[];
    Section?: Pick<ISection, "name">[];
    Subsection?: Pick<ISubsection, "name" | "sections">[];
  };
}

const schema = useRuntimeConfig().public.schema;

const { data, error } = await useFetch<CatalogueResponse>(
  `/${schema}/graphql`,
  {
    key: "catalogue",
    method: "POST",
    body: {
      query: `{
      AgeGroup(orderby: { order: ASC }) { name label }
      Assessment(orderby: { id: ASC }) { id name }
      Gender(orderby: { order: ASC }) { name label }
      Section(orderby: { name: ASC }) { name }
      Subsection(orderby: { name: ASC }) { name sections { name } }
    }`,
    },
  }
);

const assessments = computed(() => data.value?.data.Assessment ?? []);
const sections = computed(() =>
  groupBySection(
    data.value?.data.Section ?? [],
    data.value?.data.Subsection ?? []
  )
);
const ageGroups = computed(() => toOptions(data.value?.data.AgeGroup));
const genders = computed(() => toOptions(data.value?.data.Gender));

const selectedSubsection = ref<string | null>(null);
const filters = ref<ParticipantFilters>(emptyParticipantFilters());

function toOptions(terms: Pick<IGender, "name" | "label">[] = []) {
  return terms.map(({ name, label }) => ({ value: name, label }));
}
</script>

<template>
  <div class="min-h-screen bg-base-gradient">
    <Container wide class="py-7.5">
      <h1 class="mb-7.5 font-display text-heading-6xl text-title">
        Hello Lifelines
      </h1>

      <div class="grid grid-cols-1 lg:grid-cols-3 items-start gap-7.5">
        <aside
          class="p-5 rounded-t-base rounded-b-alt bg-sidebar-gradient text-search-filter-title"
          aria-label="Sections and filters"
        >
          <h2 class="mb-5 uppercase font-display text-heading-3xl">Sections</h2>
          <Message v-if="error" id="sections-error" invalid>
            The sections and filters could not be loaded. Check that the
            database "{{ schema }}" exists and that you have access to it.
          </Message>
          <template v-else>
            <SectionList
              :sections="sections"
              v-model:selectedSubsection="selectedSubsection"
            />
            <h2 class="mt-7.5 mb-5 uppercase font-display text-heading-3xl">
              Filters
            </h2>
            <ParticipantFilterForm
              v-model="filters"
              :ageGroups="ageGroups"
              :genders="genders"
            />
          </template>
        </aside>

        <main
          class="lg:col-span-2 min-w-0 p-5 overflow-x-auto rounded-t-base rounded-b-alt bg-content text-title-contrast shadow-primary"
          aria-labelledby="grid-title"
        >
          <h2
            id="grid-title"
            class="mb-5 uppercase font-display text-heading-3xl"
          >
            Variables
          </h2>
          <template v-if="selectedSubsection">
            <p class="mb-5">
              Selected subsection: <strong>{{ selectedSubsection }}</strong>
            </p>
            <VariableGrid
              :schema="schema"
              :subsection="selectedSubsection"
              :assessments="assessments"
              :filters="filters"
            />
          </template>
          <p v-else>Select a subsection to see its variables.</p>
        </main>
      </div>
    </Container>
  </div>
</template>
