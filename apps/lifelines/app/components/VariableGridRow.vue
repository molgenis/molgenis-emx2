<script setup lang="ts">
import { computed } from "vue";
import TableCell from "../../../tailwind-components/app/components/TableCell.vue";
import TableHead from "../../../tailwind-components/app/components/TableHead.vue";
import TableRow from "../../../tailwind-components/app/components/TableRow.vue";
import type { IAssessment } from "../../interfaces/generated/lifelines";
import { formatCount } from "../utils/formatCount";
import type { VariableRow } from "../utils/participantCounts";
import type { Cell } from "../utils/selection";
import SelectToggle from "./SelectToggle.vue";

const props = defineProps<{
  row: VariableRow;
  assessments: Pick<IAssessment, "id" | "name">[];
  selectedIds?: number[];
}>();

const emit = defineEmits<{ toggle: [cells: Cell[]] }>();

const title = computed(() => props.row.label || props.row.name);
const measuredIds = computed(() =>
  props.assessments
    .map(({ id }) => id)
    .filter((id) => props.row.counts[id] !== undefined)
);
const isRowSelected = computed(
  () => measuredIds.value.length > 0 && measuredIds.value.every(isSelected)
);

function isSelected(assessmentId: number) {
  return props.selectedIds?.includes(assessmentId) ?? false;
}

function toggle(assessmentIds: number[]) {
  emit(
    "toggle",
    assessmentIds.map((assessmentId) => ({
      variableId: props.row.id,
      assessmentId,
    }))
  );
}
</script>

<template>
  <TableRow disabled>
    <TableHead
      scope="row"
      class="sticky left-0 z-10 min-w-40 sm:min-w-60 bg-content"
    >
      {{ title }}
      <span v-if="row.label" class="block text-body-sm font-normal">
        {{ row.name }}
      </span>
    </TableHead>
    <TableCell class="text-center">
      <SelectToggle
        v-if="measuredIds.length"
        label="All"
        :description="`All shown assessments of ${title}`"
        :selected="isRowSelected"
        @click="toggle(measuredIds)"
      />
    </TableCell>
    <TableCell
      v-for="{ id, name } in assessments"
      :key="id"
      class="text-center"
    >
      <SelectToggle
        v-if="row.counts[id] !== undefined"
        :label="formatCount(row.counts[id] ?? 0)"
        :description="`${formatCount(
          row.counts[id] ?? 0
        )} participants, ${title} in ${name}`"
        :selected="isSelected(id)"
        @click="toggle([id])"
      />
      <template v-else>
        <span aria-hidden="true">–</span>
        <span class="sr-only">not measured</span>
      </template>
    </TableCell>
  </TableRow>
</template>
