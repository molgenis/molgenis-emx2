<script setup lang="ts">
import { useFetch, useHead, useRoute } from "nuxt/app";
import { FetchError } from "ofetch";
import { computed, onBeforeUnmount, ref } from "vue";
import type {
  ITableMetaData,
  Task,
} from "../../../../metadata-utils/src/types";
import BreadCrumbs from "../../../../tailwind-components/app/components/BreadCrumbs.vue";
import Button from "../../../../tailwind-components/app/components/Button.vue";
import Container from "../../../../tailwind-components/app/components/Container.vue";
import ContentBlock from "../../../../tailwind-components/app/components/content/ContentBlock.vue";
import InputFile from "../../../../tailwind-components/app/components/input/File.vue";
import Message from "../../../../tailwind-components/app/components/Message.vue";
import PageHeader from "../../../../tailwind-components/app/components/PageHeader.vue";
import TaskProgressModal from "../../../../tailwind-components/app/components/task/ProgressModal.vue";
import Hyperlink from "../../../../tailwind-components/app/components/text/Hyperlink.vue";
import { useSchemaPermissions } from "../../../../tailwind-components/app/composables/useSchemaPermissions";
import { useSession } from "../../../../tailwind-components/app/composables/useSession";
import { withBasePath } from "../../../../metadata-utils/src/basePath";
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

const TEXT_FORMATS = ["csv", "json", "yaml"];
const BINARY_FORMATS: Record<string, string> = { xlsx: "excel", zip: "zip" };

const file = ref<File | null>(null);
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

function createUploadRequest(upload: File): Promise<UploadResponse> | null {
  const nameParts = upload.name.split(".");
  const extension = nameParts[nameParts.length - 1]?.toLowerCase() ?? "";
  if (TEXT_FORMATS.includes(extension)) {
    return upload.text().then((body) =>
      $fetch<UploadResponse>(
        withBasePath(`/${schema}/api/${extension}?async=true`),
        {
          baseURL: "/",
          method: "POST",
          responseType: "json",
          body,
          headers: { fileName: nameParts[0] ?? "" },
        }
      )
    );
  }
  if (BINARY_FORMATS[extension]) {
    const formData = new FormData();
    formData.append("file", upload);
    return $fetch<UploadResponse>(
      withBasePath(`/${schema}/api/${BINARY_FORMATS[extension]}?async=true`),
      { baseURL: "/", method: "POST", body: formData }
    );
  }
  fileError.value = `Files with extension '${extension}' cannot be imported. Use an excel, csv, zip, json or yaml file.`;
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
  file.value = null;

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
  if (cause instanceof FetchError) {
    return cause.data?.errors?.[0]?.message ?? cause.message;
  }
  return cause instanceof Error ? cause.message : String(cause);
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
          Import data by uploading files in excel, csv, zip, json or yaml
          format.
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
          <Hyperlink
            type="static"
            :to="withBasePath(`/${schema}/api/csv`)"
            label="csv"
          />
          /
          <Hyperlink
            type="static"
            :to="withBasePath(`/${schema}/api/json`)"
            label="json"
          />
          /
          <Hyperlink
            type="static"
            :to="withBasePath(`/${schema}/api/yaml`)"
            label="yaml"
          />
        </p>
        <p>
          Export schema and data in one file as
          <Hyperlink
            type="static"
            :to="withBasePath(`/${schema}/api/excel`)"
            label="excel"
          />
          /
          <Hyperlink
            type="static"
            :to="withBasePath(`/${schema}/api/zip`)"
            label="csv.zip"
          />
          /
          <Hyperlink
            type="static"
            :to="withBasePath(`/${schema}/api/ttl`)"
            label="ttl"
          />
          /
          <Hyperlink
            type="static"
            :to="withBasePath(`/${schema}/api/jsonld`)"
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
                :to="withBasePath(`/${schema}/api/csv/settings`)"
                label="csv"
              />
            </li>
            <li v-if="isManager">
              Members:
              <Hyperlink
                type="static"
                :to="withBasePath(`/${schema}/api/csv/members`)"
                label="csv"
              />
            </li>
            <li v-if="isManager">
              Changelog:
              <Hyperlink
                type="static"
                :to="
                  withBasePath(
                    `/${schema}/api/csv/changelog?limit=100&offset=0`
                  )
                "
                label="csv"
              />
            </li>
          </ul>
        </div>
        <p>
          Export the first 1000 rows of every table as
          <Hyperlink
            type="static"
            :to="withBasePath(`/${schema}/api/json/_data`)"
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
                :to="withBasePath(`/${schema}/api/csv/${table.id}`)"
                label="csv"
              />
              /
              <Hyperlink
                type="static"
                :to="withBasePath(`/${schema}/api/excel/${table.id}`)"
                label="excel"
              />
              /
              <Hyperlink
                type="static"
                :to="withBasePath(`/${schema}/api/json/${table.id}`)"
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
