<script setup lang="ts">
import { useFetch, useHead, useRoute } from "nuxt/app";
import { computed, onBeforeUnmount, ref } from "vue";
import type {
  ITableMetaData,
  Task,
} from "../../../../metadata-utils/src/types";
import BreadCrumbs from "../../../../tailwind-components/app/components/BreadCrumbs.vue";
import Button from "../../../../tailwind-components/app/components/Button.vue";
import InputCheckbox from "../../../../tailwind-components/app/components/input/Checkbox.vue";
import Container from "../../../../tailwind-components/app/components/Container.vue";
import ContentBlock from "../../../../tailwind-components/app/components/content/ContentBlock.vue";
import InputFile from "../../../../tailwind-components/app/components/input/File.vue";
import InputString from "../../../../tailwind-components/app/components/input/String.vue";
import Message from "../../../../tailwind-components/app/components/Message.vue";
import PageHeader from "../../../../tailwind-components/app/components/PageHeader.vue";
import TaskProgressModal from "../../../../tailwind-components/app/components/task/ProgressModal.vue";
import Hyperlink from "../../../../tailwind-components/app/components/text/Hyperlink.vue";
import { useSchemaPermissions } from "../../../../tailwind-components/app/composables/useSchemaPermissions";
import { useSession } from "../../../../tailwind-components/app/composables/useSession";
import { useTask } from "../../../../tailwind-components/app/composables/useTask";
import type { Crumb } from "../../../../tailwind-components/types/types";

const route = useRoute();
const schema = (
  Array.isArray(route.params.schema)
    ? route.params.schema[0]
    : route.params.schema
) as string;

useHead({ title: `Up/Download - ${schema} - Molgenis` });

const crumbs: Crumb[] = [
  { label: schema, url: `/${schema}` },
  { label: "up/download", url: "" },
];

interface SchemaResponse {
  data: {
    _schema: { id: string; label: string; tables: ITableMetaData[] };
  };
}

const { data: schemaData, refresh: refreshSchema } =
  await useFetch<SchemaResponse>(`/${schema}/graphql`, {
    key: `updownload-tables-for-${schema}`,
    method: "POST",
    body: { query: `{_schema{id,label,tables{id,label,tableType}}}` },
  });

const { isAdmin } = await useSession();
const { roles, tablePermissions } = await useSchemaPermissions(schema);

const canUpload = computed(
  () =>
    isAdmin.value ||
    roles.value.includes("Editor") ||
    tablePermissions.value.some(
      (permission) =>
        permission.canInsert || permission.canUpdate || permission.canDelete
    )
);

const canDownload = computed(() => isAdmin.value || roles.value.length > 0);

const isManager = computed(
  () => isAdmin.value || roles.value.includes("Manager")
);

const visibleTables = computed<ITableMetaData[]>(() => {
  const tables = schemaData.value?.data?._schema?.tables ?? [];
  if (isAdmin.value || roles.value.includes("Viewer")) {
    return tables;
  }
  return tables.filter(
    (table) =>
      table.tableType === "ONTOLOGIES" ||
      tablePermissions.value.some(
        (permission) => permission.id === table.id && permission.canView
      )
  );
});

const VCF_TABLE_ID = "ObservedVariants";
const VCF_FILE_NAME = /\.vcf(\.gz)?$/i;
const VCF_NO_ANSWER =
  "The server did not send a readable answer, so the load may still be running. Do not load this file again yet: two loads at the same time make duplicates. First check the table Observed variants. When no more rows are added, you can safely load the file again.";

const vcfOffered = computed(() =>
  (schemaData.value?.data?._schema?.tables ?? []).some(
    (table) => table.id === VCF_TABLE_ID
  )
);
const formatList = computed(() =>
  vcfOffered.value
    ? "excel, csv, zip, json, yaml or vcf"
    : "excel, csv, zip, json or yaml"
);

const TEXT_FORMATS = ["csv", "json", "yaml"];
const BINARY_FORMATS: Record<string, string> = { xlsx: "excel", zip: "zip" };

const file = ref<File | null>(null);
const vcfGrch38 = ref(false);
const vcfExperiment = ref("");
const showVcfControls = computed(
  () => vcfOffered.value && !!file.value && VCF_FILE_NAME.test(file.value.name)
);
const fileError = ref<string | null>(null);
const importFileName = ref("");
const progressVisible = ref(false);
const importRunning = ref(false);
const importFinished = ref(false);
const task = ref<Task | null>(null);
const error = ref<string | null>(null);
const warning = ref<string | null>(null);
const success = ref<string | null>(null);
let stopMonitor: (() => void) | null = null;

interface UploadResponse {
  id?: string;
  message?: string;
  warning?: string;
}

function refusalMessage(cause: unknown): string | null {
  const data = (cause as { data?: { errors?: { message?: string }[] } })?.data;
  return data?.errors?.[0]?.message ?? null;
}

async function sendVcf(upload: File): Promise<UploadResponse> {
  const parameters: string[] = [];
  if (vcfGrch38.value) {
    parameters.push("assembly=GRCh38");
  }
  const experiment = vcfExperiment.value.trim();
  if (experiment) {
    parameters.push(`experiment=${encodeURIComponent(experiment)}`);
  }
  const query = parameters.length ? `?${parameters.join("&")}` : "";
  let answer: unknown;
  try {
    answer = await $fetch(`/${schema}/api/vcf${query}`, {
      baseURL: "/",
      method: "POST",
      body: upload,
    });
  } catch (cause) {
    console.error(cause);
    throw new Error(refusalMessage(cause) ?? VCF_NO_ANSWER);
  }
  const message = (answer as UploadResponse | null)?.message;
  if (typeof message !== "string") {
    throw new Error(VCF_NO_ANSWER);
  }
  return { message };
}

function createUploadRequest(upload: File): Promise<UploadResponse> | null {
  if (showVcfControls.value) {
    return sendVcf(upload);
  }
  const nameParts = upload.name.split(".");
  const extension = nameParts[nameParts.length - 1]?.toLowerCase() ?? "";
  if (TEXT_FORMATS.includes(extension)) {
    return upload.text().then((body) =>
      $fetch<UploadResponse>(`/${schema}/api/${extension}?async=true`, {
        baseURL: "/",
        method: "POST",
        responseType: "json",
        body,
        headers: { fileName: nameParts[0] ?? "" },
      })
    );
  }
  if (BINARY_FORMATS[extension]) {
    const formData = new FormData();
    formData.append("file", upload);
    return $fetch<UploadResponse>(
      `/${schema}/api/${BINARY_FORMATS[extension]}?async=true`,
      { baseURL: "/", method: "POST", body: formData }
    );
  }
  fileError.value = `Files with extension '${extension}' cannot be imported. Use an ${formatList.value} file.`;
  return null;
}

async function upload() {
  if (!file.value) return;
  fileError.value = null;
  const request = createUploadRequest(file.value);
  if (!request) return;

  resetImport();
  importFileName.value = file.value.name;
  importRunning.value = true;
  progressVisible.value = true;
  const isVcf = showVcfControls.value;
  if (!isVcf) {
    file.value = null;
  }

  try {
    const response = await request;
    if (response.id) {
      await monitorTask(response.id);
    } else {
      success.value = response.message ?? "Import completed";
      warning.value = response.warning ?? null;
    }
  } catch (uploadError) {
    error.value = toErrorMessage(uploadError);
  } finally {
    if (isVcf) {
      file.value = null;
    }
    vcfGrch38.value = false;
    vcfExperiment.value = "";
    importRunning.value = false;
    importFinished.value = true;
    refreshSchema();
  }
}

async function monitorTask(id: string) {
  const { stop, finished } = useTask(schema, id).monitor(task);
  stopMonitor = stop;
  await finished;
}

function resetImport() {
  stopMonitor?.();
  stopMonitor = null;
  task.value = null;
  error.value = null;
  warning.value = null;
  success.value = null;
  importFinished.value = false;
}

const importFailed = computed(
  () =>
    !!error.value ||
    task.value?.status === "ERROR" ||
    task.value?.status === "CANCELLED"
);

function toErrorMessage(cause: unknown): string {
  return (
    refusalMessage(cause) ??
    (cause instanceof Error ? cause.message : String(cause))
  );
}

onBeforeUnmount(() => stopMonitor?.());
</script>

<template>
  <Container>
    <PageHeader :title="`Up/Download for ${schema}`" align="left">
      <template #prefix>
        <BreadCrumbs align="left" :crumbs="crumbs" />
      </template>
      <template #description>
        Import and export data (tables) and metadata (schema, settings) in bulk.
      </template>
    </PageHeader>

    <TaskProgressModal
      id="import-progress"
      v-model:visible="progressVisible"
      :title="`Import ${importFileName}`"
      :task="task"
      :done="!importRunning"
      loading-text="Uploading file..."
      :error="error"
      :warning="warning"
      :success="success"
    />

    <div role="status">
      <div v-if="importRunning" class="mb-2">
        <Message id="import-running">
          <span class="grow ml-2">
            Import of {{ importFileName }} is running.
          </span>
          <Button
            type="outline"
            size="tiny"
            label="Show progress"
            @click="progressVisible = true"
          />
        </Message>
      </div>

      <div v-else-if="importFinished" class="mb-2">
        <Message
          id="import-finished"
          :valid="!importFailed"
          :invalid="importFailed"
        >
          <span class="grow ml-2">
            Import of {{ importFileName }}
            {{ importFailed ? "failed" : "completed" }}.
          </span>
          <div class="flex items-center gap-2">
            <Button
              type="outline"
              size="tiny"
              label="Show details"
              @click="progressVisible = true"
            />
            <Button
              type="inline"
              size="tiny"
              icon="cross"
              iconOnly
              label="Dismiss"
              @click="resetImport"
            />
          </div>
        </Message>
      </div>
    </div>

    <ContentBlock class="mt-1" title="Upload">
      <Message v-if="!canUpload" id="upload-permission-warning">
        You don't have permission to upload data. Sign in with an account that
        has edit rights on this database.
      </Message>
      <div v-else class="flex flex-col gap-3">
        <label for="updownload-file-file-input">
          Import data by uploading files in {{ formatList }} format.
        </label>
        <Message v-if="fileError" id="updownload-file-error" invalid>
          {{ fileError }}
        </Message>
        <div class="flex flex-wrap items-start gap-3">
          <div class="grow max-w-xl">
            <InputFile id="updownload-file" v-model="file" />
          </div>
          <div v-if="file" class="flex items-center h-input">
            <Button
              type="primary"
              size="small"
              icon="upload-file"
              label="Import"
              :disabled="importRunning"
              @click="upload"
            />
          </div>
        </div>
        <div v-if="showVcfControls" class="flex flex-col gap-3">
          <div class="flex flex-col gap-1">
            <div class="flex items-center gap-2">
              <InputCheckbox
                id="vcf-grch38"
                v-model="vcfGrch38"
                aria-describedby="vcf-grch38-help"
                :disabled="importRunning"
              />
              <label for="vcf-grch38">The file uses genome build GRCh38</label>
            </div>
            <p id="vcf-grch38-help" class="text-body-sm text-input-description">
              Tick this when the file header does not say so.
            </p>
          </div>
          <div class="flex flex-col gap-1 max-w-xl">
            <label for="vcf-experiment">Experiment id (optional)</label>
            <InputString
              id="vcf-experiment"
              v-model="vcfExperiment"
              :disabled="importRunning"
            />
          </div>
        </div>
      </div>
    </ContentBlock>

    <ContentBlock class="mt-1" title="Download">
      <Message v-if="!canDownload" id="download-permission-warning">
        You don't have permission to download data. Sign in with an account that
        has view rights on this database.
      </Message>
      <div v-else class="flex flex-col gap-4">
        <p>Export data by downloading various file formats:</p>
        <p>
          Export schema as
          <Hyperlink type="static" :to="`/${schema}/api/csv`" label="csv" />
          /
          <Hyperlink type="static" :to="`/${schema}/api/json`" label="json" />
          /
          <Hyperlink type="static" :to="`/${schema}/api/yaml`" label="yaml" />
        </p>
        <p>
          Export schema and data in one file as
          <Hyperlink type="static" :to="`/${schema}/api/excel`" label="excel" />
          /
          <Hyperlink type="static" :to="`/${schema}/api/zip`" label="csv.zip" />
          /
          <Hyperlink type="static" :to="`/${schema}/api/ttl`" label="ttl" />
          /
          <Hyperlink
            type="static"
            :to="`/${schema}/api/jsonld`"
            label="jsonld"
          />
        </p>
        <div>
          Export schema information:
          <ul class="list-disc pl-6">
            <li>
              Settings:
              <Hyperlink
                type="static"
                :to="`/${schema}/api/csv/settings`"
                label="csv"
              />
            </li>
            <li v-if="isManager">
              Members:
              <Hyperlink
                type="static"
                :to="`/${schema}/api/csv/members`"
                label="csv"
              />
            </li>
            <li v-if="isManager">
              Changelog:
              <Hyperlink
                type="static"
                :to="`/${schema}/api/csv/changelog?limit=100&offset=0`"
                label="csv"
              />
            </li>
          </ul>
        </div>
        <p>
          Export the first 1000 rows of every table as
          <Hyperlink
            type="static"
            :to="`/${schema}/api/json/_data`"
            label="json"
          />.
        </p>
        <div v-if="visibleTables.length">
          Export specific tables (json gives the first 1000 rows, csv and excel
          give all rows):
          <ul class="list-disc pl-6">
            <li v-for="table in visibleTables" :key="table.id">
              {{ table.label }}:
              <Hyperlink
                type="static"
                :to="`/${schema}/api/csv/${table.id}`"
                label="csv"
              />
              /
              <Hyperlink
                type="static"
                :to="`/${schema}/api/excel/${table.id}`"
                label="excel"
              />
              /
              <Hyperlink
                type="static"
                :to="`/${schema}/api/json/${table.id}`"
                label="json"
              />
            </li>
          </ul>
        </div>
        <p>
          Note to programmers: the GET endpoints above also accept http POST
          requests for updates, and DELETE requests for deletions.
        </p>
      </div>
    </ContentBlock>
  </Container>
</template>
