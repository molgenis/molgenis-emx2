<script setup lang="ts">
import { ref } from "vue";
import type { IRow } from "../../../metadata-utils/src/types";
import TableEMX2 from "../../../tailwind-components/app/components/table/TableEMX2.vue";
import constants from "../../../tailwind-components/app/utils/constants";
import type {
  ITableSettings,
  RowActionItem,
} from "../../../tailwind-components/types/types";
import { SYSTEM_SCHEMA } from "../util/taskUtils";
import RunScriptModal from "./RunScriptModal.vue";

defineProps<{
  /** where the user can find the job of a script that was run */
  jobsPath: string;
}>();

const tableSettings = ref<ITableSettings>({
  page: 1,
  pageSize: constants.PAGE_SIZE_DEFAULT,
  orderby: { column: "name", direction: "ASC" },
  search: "",
});
const showRunModal = ref(false);
const scriptToRun = ref("");

function runAction(script: IRow): RowActionItem[] {
  return [
    {
      label: "Run",
      icon: "play-arrow",
      opensDialog: true,
      onSelect: () => openRunModal(String(script.name)),
    },
  ];
}

function openRunModal(scriptName: string) {
  scriptToRun.value = scriptName;
  showRunModal.value = true;
}
</script>

<template>
  <TableEMX2
    v-model:settings="tableSettings"
    :schemaId="SYSTEM_SCHEMA"
    tableId="Scripts"
    canInsert
    canUpdate
    canDelete
    :canTruncate="false"
    :showViewDetails="false"
    :enableFilters="false"
    :leadingRowActions="runAction"
  />

  <RunScriptModal
    v-if="showRunModal"
    v-model:visible="showRunModal"
    :scriptName="scriptToRun"
    :jobsPath="jobsPath"
  />
</template>
