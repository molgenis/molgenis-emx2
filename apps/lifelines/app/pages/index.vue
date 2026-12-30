<script setup lang="ts">
import { computed, ref } from "vue";
import { useFetch, useRuntimeConfig } from "#app";
import Button from "../../../tailwind-components/app/components/Button.vue";
import Container from "../../../tailwind-components/app/components/Container.vue";
import Message from "../../../tailwind-components/app/components/Message.vue";
import type {
  IAgeGroup,
  IAssessment,
  IGender,
  ISection,
  ISubsection,
} from "../../interfaces/generated/lifelines";
import AssessmentPicker from "../components/AssessmentPicker.vue";
import ParticipantCount from "../components/ParticipantCount.vue";
import ParticipantFilterForm from "../components/ParticipantFilterForm.vue";
import SectionList from "../components/SectionList.vue";
import VariableGrid from "../components/VariableGrid.vue";
import VariableSearch from "../components/VariableSearch.vue";
import { groupBySection } from "../utils/groupBySection";
import {
  emptyParticipantFilters,
  type ParticipantFilters,
} from "../utils/participantFilters";
import type { SectionSelection } from "../utils/variableFilter";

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

const selectedSection = ref<SectionSelection | null>(null);
const search = ref<string>("");
const hiddenAssessmentIds = ref<number[]>([]);
const shownAssessments = computed(() =>
  assessments.value.filter(({ id }) => !hiddenAssessmentIds.value.includes(id))
);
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

      <Message v-if="error" id="catalogue-error" invalid>
        The sections and filters could not be loaded. Check that the database
        "{{ schema }}" exists and that you have access to it.
      </Message>
      <main
        v-else
        class="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-[17rem_19rem_minmax(0,1fr)] items-start gap-7.5"
      >
        <section
          class="p-5 rounded-t-base rounded-b-alt bg-sidebar-gradient text-search-filter-title"
          aria-labelledby="participants-title"
        >
          <h2
            id="participants-title"
            class="mb-5 uppercase font-display text-heading-3xl"
          >
            Participants
          </h2>
          <ParticipantCount
            class="mb-7.5"
            :schema="schema"
            :filters="filters"
          />
          <ParticipantFilterForm
            v-model="filters"
            :ageGroups="ageGroups"
            :genders="genders"
          />
        </section>

        <section
          class="p-5 rounded-t-base rounded-b-alt bg-sidebar-gradient text-search-filter-title"
          aria-labelledby="sections-title"
        >
          <h2
            id="sections-title"
            class="mb-5 uppercase font-display text-heading-3xl"
          >
            Sections
          </h2>
          <VariableSearch v-model="search" class="mb-5" />
          <SectionList v-model="selectedSection" :sections="sections" />
          <Button
            v-if="selectedSection"
            class="mt-5"
            type="outline"
            size="small"
            label="Clear selected section"
            @click="selectedSection = null"
          />
        </section>

        <section
          class="md:col-span-2 xl:col-span-1 min-w-0 p-5 rounded-t-base rounded-b-alt bg-content text-title-contrast shadow-primary"
          aria-labelledby="data-title"
        >
          <h2
            id="data-title"
            class="mb-5 uppercase font-display text-heading-3xl"
          >
            Data
          </h2>
          <template v-if="selectedSection || search">
            <AssessmentPicker
              v-model:hiddenIds="hiddenAssessmentIds"
              class="mb-7.5"
              :assessments="assessments"
            />
            <VariableGrid
              :schema="schema"
              :section="selectedSection"
              :search="search"
              :assessments="shownAssessments"
              :filters="filters"
            />
          </template>
          <p v-else>
            Select a section or subsection, or search, to see variables.
          </p>
        </section>
      </main>
    </Container>
  </div>
</template>
