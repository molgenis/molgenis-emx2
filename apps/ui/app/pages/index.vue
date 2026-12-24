<script setup lang="ts">
import { useFetch } from "#app/composables/fetch";
import { computed, ref } from "vue";
import { navigateTo } from "#app/composables/router";
import { useSession } from "../../../tailwind-components/app/composables/useSession";
import Button from "../../../tailwind-components/app/components/Button.vue";
import PageHeader from "../../../tailwind-components/app/components/PageHeader.vue";
import Container from "../../../tailwind-components/app/components/Container.vue";

import Table from "../../../tailwind-components/app/components/Table.vue";
import TableHead from "../../../tailwind-components/app/components/TableHead.vue";
import TableHeadRow from "../../../tailwind-components/app/components/TableHeadRow.vue";
import TableRow from "../../../tailwind-components/app/components/TableRow.vue";
import TableCell from "../../../tailwind-components/app/components/TableCell.vue";
import InputSearch from "../../../tailwind-components/app/components/input/Search.vue";
import ContentBlock from "../../../tailwind-components/app/components/content/ContentBlock.vue";
import { definePageMeta } from "#imports";
import CreateDatabaseModal from "../components/CreateDatabaseModal.vue";
import CreateDatabaseProgress from "../components/CreateDatabaseProgress.vue";
import DeleteDatabaseConfirmation from "../components/DeleteDatabaseConfirmation.vue";
import EditDatabaseModal from "../components/EditDatabaseModal.vue";
import type { CreatedDatabase } from "../interfaces/interfaces";

interface Schema {
  id: string;
  label: string;
  description: string;
}

interface ILastUpdate {
  schemaName: string;
  tableName: string;
  stamp: string;
}

interface IDatabase extends Schema {
  lastUpdate?: ILastUpdate;
}

interface IDatabasesResponse {
  data: {
    _schemas: Schema[];
    _lastUpdate?: ILastUpdate[];
  };
}

const SYSTEM_DATABASE = "_SYSTEM_";

definePageMeta({
  middleware: ["system-landing-page"],
});

const { isAdmin } = await useSession();

const lastUpdateFragment = "_lastUpdate { schemaName, tableName, stamp }";

const { data, refresh } = await useFetch<IDatabasesResponse>("/graphql", {
  key: "databases",
  method: "POST",
  body: computed(() => ({
    query: `{ _schemas { id,label,description } ${
      isAdmin.value ? lastUpdateFragment : ""
    } }`,
  })),
});

function toDate(stamp: string) {
  return stamp.substring(0, 10);
}

function filterDatabases(database: IDatabase) {
  return (
    filter.value === "" ||
    database.label.toLowerCase().includes(filter.value.toLowerCase()) ||
    database.description?.toLowerCase().includes(filter.value.toLowerCase())
  );
}

function withLastUpdate(schemas: Schema[], lastUpdates: ILastUpdate[]) {
  return schemas.map((schema) => ({
    ...schema,
    lastUpdate: lastUpdates.find(
      (lastUpdate) => lastUpdate.schemaName === schema.id
    ),
  }));
}

const databases = computed<IDatabase[]>(() =>
  withLastUpdate(
    data.value?.data?._schemas ?? [],
    data.value?.data?._lastUpdate ?? []
  )
    .filter(filterDatabases)
    .sort((a, b) => a.label.localeCompare(b.label))
);

const handleSearchRequest = (search: string) => {
  filter.value = search;
};
const filter = ref("");

const databaseNames = computed(() =>
  (data.value?.data?._schemas ?? []).map((schema) => schema.id)
);

const showCreateModal = ref(false);
const showEditModal = ref(false);
const showDeleteModal = ref(false);
const selectedDatabase = ref<IDatabase | null>(null);
const createdDatabase = ref<CreatedDatabase | null>(null);
const creationRunning = ref(false);

function openEditModal(database: IDatabase) {
  selectedDatabase.value = database;
  showEditModal.value = true;
}

function openDeleteModal(database: IDatabase) {
  selectedDatabase.value = database;
  showDeleteModal.value = true;
}

function onDatabaseCreated(database: CreatedDatabase) {
  creationRunning.value = true;
  createdDatabase.value = database;
}

function onCreationFinished() {
  creationRunning.value = false;
  refresh();
}

function onDatabaseDeleted() {
  if (createdDatabase.value?.name === selectedDatabase.value?.id) {
    createdDatabase.value = null;
  }
  refresh();
}
</script>
<template>
  <Container>
    <PageHeader title="Databases" />

    <div class="flex flex-wrap justify-center items-center gap-4 mb-4">
      <InputSearch
        v-model="filter"
        placeholder="Search databases"
        id="search-input"
        class="w-full sm:w-auto"
      />
      <Button
        v-if="isAdmin"
        type="primary"
        icon="add-circle"
        :disabled="creationRunning"
        @click="showCreateModal = true"
      >
        Create database
      </Button>
    </div>

    <CreateDatabaseProgress
      v-if="createdDatabase"
      :key="createdDatabase.taskId ?? createdDatabase.name"
      class="mb-2"
      :database="createdDatabase"
      @finished="onCreationFinished"
      @dismiss="createdDatabase = null"
    />

    <ContentBlock class="mt-1" title="" description="">
      <Table>
        <template #head>
          <TableHeadRow stacked>
            <TableHead>name</TableHead>
            <TableHead>description</TableHead>
            <TableHead v-if="isAdmin">last updated</TableHead>
            <TableHead v-if="isAdmin">
              <span class="sr-only">actions</span>
            </TableHead>
          </TableHeadRow>
        </template>
        <template #body>
          <TableRow
            v-for="database in databases"
            :key="database.id"
            stacked
            @click="navigateTo(`/${database.id}`)"
          >
            <TableCell stacked>
              <NuxtLink
                :to="`/${database.id}`"
                class="block min-h-11 sm:min-h-0"
                @click.stop
              >
                {{ database.label }}
              </NuxtLink>
            </TableCell>
            <TableCell stacked label="description">{{
              database.description
            }}</TableCell>
            <TableCell v-if="isAdmin" stacked label="last updated">
              <template v-if="database.lastUpdate">
                {{ toDate(database.lastUpdate.stamp) }}
                ({{ database.lastUpdate.tableName }})
              </template>
            </TableCell>
            <TableCell v-if="isAdmin" stacked @click.stop>
              <div class="flex sm:justify-end [&_button]:text-table-row">
                <Button
                  iconOnly
                  type="inline"
                  size="small"
                  icon="edit"
                  :label="`Edit database: ${database.label}`"
                  @click="openEditModal(database)"
                />
                <Button
                  v-if="database.id !== SYSTEM_DATABASE"
                  iconOnly
                  type="inline"
                  size="small"
                  icon="trash"
                  :label="`Delete database: ${database.label}`"
                  @click="openDeleteModal(database)"
                />
              </div>
            </TableCell>
          </TableRow>
        </template>
      </Table>
    </ContentBlock>

    <template v-if="isAdmin">
      <CreateDatabaseModal
        v-model:visible="showCreateModal"
        :existingNames="databaseNames"
        @created="onDatabaseCreated"
      />
      <EditDatabaseModal
        v-model:visible="showEditModal"
        :databaseId="selectedDatabase?.id ?? ''"
        :databaseDescription="selectedDatabase?.description ?? ''"
        @updated="refresh"
      />
      <DeleteDatabaseConfirmation
        v-model:visible="showDeleteModal"
        :databaseId="selectedDatabase?.id ?? ''"
        @deleted="onDatabaseDeleted"
      />
    </template>
  </Container>
</template>
