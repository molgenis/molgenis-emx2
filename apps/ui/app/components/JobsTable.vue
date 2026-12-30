<script setup lang="ts">
import { ref, useTemplateRef } from "vue";
import type { IRow } from "../../../metadata-utils/src/types";
import FormError from "../../../tailwind-components/app/components/form/Error.vue";
import TableEMX2 from "../../../tailwind-components/app/components/table/TableEMX2.vue";
import constants from "../../../tailwind-components/app/utils/constants";
import type {
  ITableSettings,
  RowActionItem,
} from "../../../tailwind-components/types/types";
import { getAdminErrorMessage } from "../util/adminUtils";
import { cancelJob, isRunningJob, SYSTEM_SCHEMA } from "../util/taskUtils";
import JobDetailsModal from "./JobDetailsModal.vue";

const tableSettings = ref<ITableSettings>({
  page: 1,
  pageSize: constants.PAGE_SIZE_DEFAULT,
  orderby: { column: "submitDate", direction: "DESC" },
  search: "",
});
const jobsTable = useTemplateRef("jobsTable");
const showDetailsModal = ref(false);
const jobInModal = ref<IRow>();
const cancelErrorMessage = ref("");

function jobActions(job: IRow): RowActionItem[] {
  const actions: RowActionItem[] = [
    {
      label: "View details",
      icon: "info",
      opensDialog: true,
      onSelect: () => openDetailsModal(job),
    },
  ];
  if (isRunningJob(job)) {
    actions.push({
      label: "Cancel job",
      icon: "cross",
      onSelect: () => cancel(job),
    });
  }
  return actions;
}

async function cancel(job: IRow) {
  cancelErrorMessage.value = "";
  try {
    await cancelJob(String(job.id));
  } catch (error) {
    cancelErrorMessage.value = getAdminErrorMessage(
      error,
      "Error cancelling job"
    );
  }
  await jobsTable.value?.refresh();
}

function openDetailsModal(job: IRow) {
  jobInModal.value = job;
  showDetailsModal.value = true;
}
</script>

<template>
  <FormError
    v-if="cancelErrorMessage"
    id="cancel-job-error"
    class="mb-4"
    :message="cancelErrorMessage"
    :showPrevNextButtons="false"
  />

  <TableEMX2
    ref="jobsTable"
    v-model:settings="tableSettings"
    :schemaId="SYSTEM_SCHEMA"
    tableId="Jobs"
    canDelete
    :enableFilters="false"
    :leadingRowActions="jobActions"
    @view-details="openDetailsModal"
  />

  <JobDetailsModal
    v-if="showDetailsModal && jobInModal"
    v-model:visible="showDetailsModal"
    :job="jobInModal"
    @finished="jobsTable?.refresh()"
  />
</template>
