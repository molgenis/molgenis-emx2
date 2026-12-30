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

const props = defineProps<{
  schema: string;
  subsection: string;
  assessments: Pick<IAssessment, "id" | "name">[];
  filters: ParticipantFilters;
}>();

const { data: rows, status } = useAsyncData(
  () => `variables-${props.schema}-${props.subsection}`,
  () => fetchVariableRows(props.schema, props.subsection, props.filters),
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
    <p v-if="!rows?.length">This subsection has no variables.</p>
    <Table
      v-else
      :aria-busy="isUpdating"
      class="transition-opacity"
      :class="{ 'opacity-50': isUpdating }"
    >
      <template #head>
        <TableHeadRow>
          <TableHead scope="col">Variable</TableHead>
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
          <TableHead scope="row">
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
  </LoadingContent>
</template>
