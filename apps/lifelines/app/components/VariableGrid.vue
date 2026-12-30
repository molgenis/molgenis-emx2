<script setup lang="ts">
import { computed } from "vue";
import { useAsyncData } from "#app";
import LoadingContent from "../../../tailwind-components/app/components/LoadingContent.vue";
import Table from "../../../tailwind-components/app/components/Table.vue";
import TableCell from "../../../tailwind-components/app/components/TableCell.vue";
import TableHead from "../../../tailwind-components/app/components/TableHead.vue";
import TableHeadRow from "../../../tailwind-components/app/components/TableHeadRow.vue";
import TableRow from "../../../tailwind-components/app/components/TableRow.vue";
import type { IAssessment } from "../../interfaces/generated/lifelines";
import { fetchVariableRows } from "../composables/fetchVariableRows";
import { formatCount } from "../utils/formatCount";
import type { ParticipantFilters } from "../utils/participantFilters";
import {
  toVariableFilter,
  type SectionSelection,
} from "../utils/variableFilter";

const props = defineProps<{
  schema: string;
  section: SectionSelection | null;
  search: string;
  assessments: Pick<IAssessment, "id" | "name">[];
  filters: ParticipantFilters;
}>();

const variableFilter = computed(() =>
  toVariableFilter(props.section, props.search)
);

const { data: rows, status } = useAsyncData(
  () => `variables-${props.schema}-${JSON.stringify(variableFilter.value)}`,
  () => fetchVariableRows(props.schema, variableFilter.value, props.filters),
  { watch: [() => props.filters] }
);

// Keep the grid in place while a changed filter updates its counts
const isUpdating = computed(() => status.value === "pending" && !!rows.value);
</script>

<template>
  <LoadingContent
    id="variable-grid"
    :status="isUpdating ? 'success' : status"
    loadingText="Loading variables"
    errorText="The variables could not be loaded. Reload the page to try again."
    :showSlotOnError="false"
  >
    <p class="mb-5" role="status">
      <strong>{{ rows?.length ?? 0 }}</strong>
      {{ rows?.length === 1 ? "variable" : "variables" }}
      <template v-if="section">
        in <strong>{{ section.name }}</strong>
      </template>
      <template v-if="search">
        matching <strong>{{ search }}</strong>
      </template>
    </p>
    <div
      v-if="rows?.length"
      class="relative overflow-x-auto"
      role="region"
      aria-label="Participants per variable and assessment"
      tabindex="0"
    >
      <Table
        :aria-busy="isUpdating"
        class="transition-opacity"
        :class="{ 'opacity-50': isUpdating }"
      >
        <template #head>
          <TableHeadRow>
            <TableHead scope="col" class="sticky left-0 z-10 bg-content"
              >Variable</TableHead
            >
            <TableHead
              v-for="assessment in assessments"
              :key="assessment.id"
              scope="col"
              class="text-center"
              noWrap
            >
              {{ assessment.name }}
            </TableHead>
          </TableHeadRow>
        </template>
        <template #body>
          <TableRow v-for="row in rows" :key="row.id" disabled>
            <TableHead
              scope="row"
              class="sticky left-0 z-10 min-w-40 sm:min-w-60 bg-content"
            >
              {{ row.label || row.name }}
              <span v-if="row.label" class="block text-body-sm font-normal">
                {{ row.name }}
              </span>
            </TableHead>
            <TableCell
              v-for="assessment in assessments"
              :key="assessment.id"
              class="text-center"
            >
              <template v-if="row.counts[assessment.id] !== undefined">
                {{ formatCount(row.counts[assessment.id] ?? 0) }}
              </template>
              <template v-else>
                <span aria-hidden="true">–</span>
                <span class="sr-only">not measured</span>
              </template>
            </TableCell>
          </TableRow>
        </template>
      </Table>
    </div>
  </LoadingContent>
</template>
