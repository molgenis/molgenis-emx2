<script setup lang="ts">
import { computed } from "vue";
import { useAsyncData } from "#app";
import LoadingContent from "../../../tailwind-components/app/components/LoadingContent.vue";
import Table from "../../../tailwind-components/app/components/Table.vue";
import TableHead from "../../../tailwind-components/app/components/TableHead.vue";
import TableHeadRow from "../../../tailwind-components/app/components/TableHeadRow.vue";
import type { IAssessment } from "../../interfaces/generated/lifelines";
import { fetchVariableRows } from "../composables/fetchVariableRows";
import type { ParticipantFilters } from "../utils/participantFilters";
import {
  areAllSelected,
  toggleCells,
  type Cell,
  type Selection,
} from "../utils/selection";
import {
  toVariableFilter,
  type SectionSelection,
} from "../utils/variableFilter";
import SelectToggle from "./SelectToggle.vue";
import VariableGridRow from "./VariableGridRow.vue";

const props = defineProps<{
  schema: string;
  section: SectionSelection | null;
  search: string;
  assessments: Pick<IAssessment, "id" | "name">[];
  filters: ParticipantFilters;
}>();

const selection = defineModel<Selection>("selection", { required: true });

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

const columns = computed(() =>
  props.assessments.map(({ id, name }) => {
    const cells = (rows.value ?? [])
      .filter((row) => row.counts[id] !== undefined)
      .map((row) => ({ variableId: row.id, assessmentId: id }));
    return { id, name, cells };
  })
);

function toggle(cells: Cell[]) {
  selection.value = toggleCells(selection.value, cells);
}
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
            <TableHead scope="col" class="text-center">
              <span class="sr-only">All assessments</span>
            </TableHead>
            <TableHead
              v-for="{ id, name, cells } in columns"
              :key="id"
              scope="col"
              class="text-center"
              noWrap
            >
              <span class="block mb-1">{{ name }}</span>
              <SelectToggle
                v-if="cells.length"
                label="All"
                :description="`All shown variables in ${name}`"
                :selected="areAllSelected(selection, cells)"
                @click="toggle(cells)"
              />
            </TableHead>
          </TableHeadRow>
        </template>
        <template #body>
          <VariableGridRow
            v-for="row in rows"
            :key="row.id"
            :row="row"
            :assessments="assessments"
            :selectedIds="selection[row.id]"
            @toggle="toggle"
          />
        </template>
      </Table>
    </div>
  </LoadingContent>
</template>
