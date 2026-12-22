<script setup lang="ts">
import { useAsyncData, useHead, useRoute } from "nuxt/app";
import { computed, ref, toRaw, watch } from "vue";
import { onBeforeRouteLeave } from "vue-router";
import BreadCrumbs from "../../../../tailwind-components/app/components/BreadCrumbs.vue";
import Button from "../../../../tailwind-components/app/components/Button.vue";
import Container from "../../../../tailwind-components/app/components/Container.vue";
import ContentBlock from "../../../../tailwind-components/app/components/content/ContentBlock.vue";
import SidebarLayout from "../../../../tailwind-components/app/components/display/SidebarLayout.vue";
import Message from "../../../../tailwind-components/app/components/Message.vue";
import PageHeader from "../../../../tailwind-components/app/components/PageHeader.vue";
import Table from "../../../../tailwind-components/app/components/Table.vue";
import TableCell from "../../../../tailwind-components/app/components/TableCell.vue";
import TableHead from "../../../../tailwind-components/app/components/TableHead.vue";
import TableHeadRow from "../../../../tailwind-components/app/components/TableHeadRow.vue";
import TableRow from "../../../../tailwind-components/app/components/TableRow.vue";
import { useSchemaPermissions } from "../../../../tailwind-components/app/composables/useSchemaPermissions";
import { errorToMessage } from "../../../../tailwind-components/app/utils/errorToMessage";
import { toStringValue } from "../../../../tailwind-components/app/utils/typeUtils";
import type { Crumb } from "../../../../tailwind-components/types/types";
import ColumnModal from "../../components/schema/ColumnModal.vue";
import FormPreviewModal from "../../components/schema/FormPreviewModal.vue";
import SchemaLegend from "../../components/schema/SchemaLegend.vue";
import LocalizedValues from "../../components/schema/LocalizedValues.vue";
import RowActions from "../../components/schema/RowActions.vue";
import TableModal from "../../components/schema/TableModal.vue";
import TableSection from "../../components/schema/TableSection.vue";
import { useActiveSection } from "../../composables/useActiveSection";
import {
  addOntology,
  addTable,
  anchorId,
  cloneDeep,
  insertColumn,
  moveColumn,
  parseLocales,
  replaceColumn,
  SAVE_SCHEMA_MUTATION,
  SCHEMA_EDITOR_QUERY,
  toEditorSchema,
  toggleDropColumn,
  fetchSchemaTables,
  otherSchemaNames,
  toFormMetadata,
  toggleDropTable,
  toSaveTables,
  updateTable,
  withSubclasses,
  type IEditorColumn,
  type IEditorSchema,
  type IEditorTable,
  type ISchemaResponse,
} from "../../util/schemaEditorUtils";

interface ISchemaEditorResponse {
  data: {
    _session: { schemas: string[] };
    _settings: { key: string; value: string }[];
    _schema: ISchemaResponse;
  };
}

interface ITableModalState {
  kind: "table" | "ontology";
  table?: IEditorTable;
  rootTable?: IEditorTable;
}

interface IColumnModalState {
  rootTable: IEditorTable;
  column?: IEditorColumn;
  ownerTable?: string;
  insertIndex: number;
}

const SECTION_SCROLL_OFFSET_PX = 120;
const UNSAVED_CHANGES_WARNING =
  "You have unsaved changes to the schema. Leave this page and lose them?";

const route = useRoute();
const schemaId = toStringValue(route.params.schema, "schema route parameter");

useHead({ title: `Schema - ${schemaId} - Molgenis` });

const crumbs: Crumb[] = [
  { label: schemaId, url: `/${schemaId}` },
  { label: "schema", url: "" },
];

const { canManage } = await useSchemaPermissions(schemaId);

const {
  data: response,
  error: loadError,
  refresh,
} = await useAsyncData(`schema-editor-${schemaId}`, () =>
  $fetch<ISchemaEditorResponse>(`/${schemaId}/graphql`, {
    method: "POST",
    body: { query: SCHEMA_EDITOR_QUERY },
  })
);

const loadedSchema = computed<IEditorSchema>(() =>
  toEditorSchema(response.value?.data._schema ?? { name: schemaId, tables: [] })
);
const schema = ref<IEditorSchema>(cloneDeep(loadedSchema.value));
watch(loadedSchema, (value) => (schema.value = cloneDeep(value)));

const schemaNames = computed(() => response.value?.data._session.schemas ?? []);
const locales = computed(() =>
  parseLocales(
    response.value?.data._settings?.find((setting) => setting.key === "locales")
      ?.value
  )
);

const saving = ref(false);
const saveError = ref("");
const saveSuccess = ref("");

const loadedSchemaJson = computed(() => JSON.stringify(loadedSchema.value));
const dirty = ref(false);

function checkDirty() {
  dirty.value = JSON.stringify(toRaw(schema.value)) !== loadedSchemaJson.value;
}

function edit(change: () => void) {
  change();
  saveSuccess.value = "";
  checkDirty();
}

watch([schema, loadedSchemaJson], checkDirty, { immediate: true });

const tableModal = ref<ITableModalState | null>(null);
const tableModalVisible = ref(false);
const columnModal = ref<IColumnModalState | null>(null);
const columnModalVisible = ref(false);

const sectionIds = computed<string[]>(() => [
  ...schema.value.tables.flatMap((table) =>
    withSubclasses(table).map((owner) => anchorId(owner.name))
  ),
  ...schema.value.ontologies.map((ontology) => anchorId(ontology.name)),
]);

const { activeId, goToSection } = useActiveSection(
  sectionIds,
  SECTION_SCROLL_OFFSET_PX
);

const previewTableName = ref<string>();
const previewVisible = ref(false);
const otherSchemaTables = ref<Record<string, IEditorTable[]>>({});
const previewMetadata = computed(() =>
  previewTableName.value
    ? toFormMetadata(
        schema.value,
        schemaId,
        previewTableName.value,
        otherSchemaTables.value
      )
    : undefined
);

async function loadOtherSchemaTables(tableName: string) {
  const missing = otherSchemaNames(schema.value, schemaId, tableName).filter(
    (name) => !(name in otherSchemaTables.value)
  );
  const loaded = await Promise.all(
    missing.map(async (name) => {
      try {
        return [name, await fetchSchemaTables(name)] as const;
      } catch {
        return [name, []] as const;
      }
    })
  );
  otherSchemaTables.value = {
    ...otherSchemaTables.value,
    ...Object.fromEntries(loaded),
  };
}

async function openFormPreview(tableName: string) {
  await loadOtherSchemaTables(tableName);
  previewTableName.value = tableName;
  previewVisible.value = true;
}

function openTableModal(state: ITableModalState) {
  tableModal.value = state;
  tableModalVisible.value = true;
}

function applyTable(updated: IEditorTable) {
  const state = tableModal.value;
  if (!state) {
    return;
  }
  edit(() => {
    if (state.table) {
      updateTable(schema.value, state.table, updated);
    } else if (state.kind === "ontology") {
      addOntology(schema.value, updated);
    } else {
      addTable(schema.value, updated);
    }
  });
}

function openColumnModal(state: IColumnModalState) {
  columnModal.value = state;
  columnModalVisible.value = true;
}

function applyColumn(column: IEditorColumn) {
  const state = columnModal.value;
  if (!state) {
    return;
  }
  edit(() => {
    if (state.column) {
      replaceColumn(state.rootTable, state.column, column);
    } else {
      insertColumn(state.rootTable, state.insertIndex, column);
    }
  });
}

async function save() {
  saving.value = true;
  saveError.value = "";
  saveSuccess.value = "";
  try {
    await $fetch(`/${schemaId}/graphql`, {
      method: "POST",
      body: {
        query: SAVE_SCHEMA_MUTATION,
        variables: { tables: toSaveTables(schema.value, loadedSchema.value) },
      },
    });
    await refresh();
    saveSuccess.value = "Schema saved";
  } catch (error) {
    saveError.value = errorToMessage(error, "The schema could not be saved");
  } finally {
    saving.value = false;
  }
}

function reset() {
  schema.value = cloneDeep(loadedSchema.value);
  saveError.value = "";
  saveSuccess.value = "";
}

onBeforeRouteLeave(
  () => !dirty.value || window.confirm(UNSAVED_CHANGES_WARNING)
);
</script>

<template>
  <Container>
    <PageHeader :title="`Schema ${schemaId}`" align="left">
      <template #prefix>
        <BreadCrumbs align="left" :crumbs="crumbs" />
      </template>
      <template #description>
        The tables, columns and ontologies of this database.
      </template>
    </PageHeader>

    <Message v-if="loadError" id="schema-load-error" invalid class="mb-2">
      <span class="ml-2">
        {{ errorToMessage(loadError, "The schema could not be loaded.") }}
      </span>
    </Message>

    <SidebarLayout :showSidebar="sectionIds.length > 0">
      <template #sidebar>
        <SchemaLegend
          :tables="schema.tables"
          :ontologies="schema.ontologies"
          :activeId="activeId"
          class="hidden lg:block rounded-t-base rounded-b-alt shadow-primary max-h-[calc(100vh-3.75rem)] overflow-y-auto"
          @goToSection="goToSection"
        />
      </template>
      <template #main>
        <div class="flex flex-col gap-2.5">
          <div
            v-if="canManage"
            class="sticky top-0 z-20 flex flex-wrap items-center gap-4 p-4 bg-content rounded-base shadow-primary"
          >
            <Button
              id="schema-add-table"
              type="secondary"
              size="small"
              icon="plus"
              label="Add table"
              @click="openTableModal({ kind: 'table' })"
            />
            <Button
              id="schema-add-ontology"
              type="secondary"
              size="small"
              icon="plus"
              label="Add ontology"
              @click="openTableModal({ kind: 'ontology' })"
            />
            <div role="status" class="grow min-w-0 min-h-12">
              <Message v-if="saveError" id="schema-save-error" invalid>
                <span class="grow ml-2">{{ saveError }}</span>
              </Message>
              <Message v-else-if="dirty" id="schema-unsaved-changes">
                <span class="grow ml-2">
                  You have unsaved changes to the schema.
                </span>
              </Message>
              <Message v-else-if="saveSuccess" id="schema-save-success" valid>
                <span class="grow ml-2">{{ saveSuccess }}</span>
                <Button
                  id="schema-save-success-dismiss"
                  class="-my-1"
                  type="inline"
                  size="tiny"
                  icon="cross"
                  iconOnly
                  label="Dismiss"
                  @click="saveSuccess = ''"
                />
              </Message>
            </div>
            <Button
              id="schema-reset"
              type="outline"
              size="small"
              label="Reset"
              :disabled="!dirty || saving"
              @click="reset"
            />
            <Button
              id="schema-save"
              type="primary"
              size="small"
              :label="saving ? 'Saving...' : 'Save'"
              :disabled="!dirty || saving"
              @click="save"
            />
          </div>
          <ContentBlock
            v-if="!schema.tables.length && !schema.ontologies.length"
            title="No tables yet"
          >
            <p v-if="canManage">
              Use 'Add table' to define the first table of this database.
            </p>
            <p v-else>This database has no tables.</p>
          </ContentBlock>

          <TableSection
            v-for="table in schema.tables"
            :key="table.oldName ?? table.name"
            :table="table"
            :schemaName="schema.name"
            :canEdit="canManage"
            @editTable="
              (target) =>
                openTableModal({
                  kind: 'table',
                  table: target,
                  rootTable: target === table ? undefined : table,
                })
            "
            @toggleDropTable="
              (target) => edit(() => toggleDropTable(schema, target))
            "
            @addSubclass="openTableModal({ kind: 'table', rootTable: table })"
            @previewForm="openFormPreview"
            @addColumn="
              (insertIndex, ownerTable) =>
                openColumnModal({ rootTable: table, ownerTable, insertIndex })
            "
            @editColumn="
              (column) =>
                openColumnModal({
                  rootTable: table,
                  column,
                  insertIndex: table.columns.indexOf(column),
                })
            "
            @toggleDropColumn="
              (column) => edit(() => toggleDropColumn(table, column))
            "
            @moveColumn="(from, to) => edit(() => moveColumn(table, from, to))"
          />

          <ContentBlock v-if="schema.ontologies.length" title="Ontologies">
            <Table>
              <template #head>
                <TableHeadRow>
                  <TableHead>Ontology</TableHead>
                  <TableHead>Semantics</TableHead>
                  <TableHead>Description</TableHead>
                </TableHeadRow>
              </template>
              <template #body>
                <TableRow
                  v-for="ontology in schema.ontologies"
                  :key="ontology.oldName ?? ontology.name"
                  :id="anchorId(ontology.name)"
                  class="group scroll-mt-28 hover:bg-hover"
                  :class="{ 'line-through': ontology.drop }"
                  disabled
                >
                  <TableCell class="relative font-bold text-link">
                    <RowActions v-if="canManage">
                      <Button
                        :id="`drop-ontology-${ontology.name}`"
                        type="inline"
                        size="small"
                        :icon="ontology.drop ? 'restart-alt' : 'trash'"
                        iconOnly
                        :label="
                          ontology.drop
                            ? `Keep ontology ${ontology.name}`
                            : `Delete ontology ${ontology.name}`
                        "
                        @click="edit(() => toggleDropTable(schema, ontology))"
                      />
                      <Button
                        :id="`edit-ontology-${ontology.name}`"
                        type="inline"
                        size="small"
                        icon="edit"
                        iconOnly
                        :label="`Edit ontology ${ontology.name}`"
                        @click="
                          openTableModal({ kind: 'ontology', table: ontology })
                        "
                      />
                    </RowActions>
                    {{ ontology.name }}
                  </TableCell>
                  <TableCell>
                    <span class="break-all">
                      {{ ontology.semantics?.join(", ") }}
                    </span>
                  </TableCell>
                  <TableCell>
                    <LocalizedValues :values="ontology.descriptions" />
                  </TableCell>
                </TableRow>
              </template>
            </Table>
          </ContentBlock>
        </div>
      </template>
    </SidebarLayout>

    <FormPreviewModal
      v-if="previewMetadata && previewVisible"
      v-model:visible="previewVisible"
      :metadata="previewMetadata"
    />

    <TableModal
      v-if="tableModal && tableModalVisible"
      v-model:visible="tableModalVisible"
      :schema="schema"
      :schemaNames="schemaNames"
      :locales="locales"
      :kind="tableModal.kind"
      :table="tableModal.table"
      :rootTable="tableModal.rootTable"
      @apply="applyTable"
    />

    <ColumnModal
      v-if="columnModal && columnModalVisible"
      v-model:visible="columnModalVisible"
      :schema="schema"
      :schemaNames="schemaNames"
      :locales="locales"
      :rootTable="columnModal.rootTable"
      :column="columnModal.column"
      :ownerTable="columnModal.ownerTable"
      @apply="applyColumn"
    />
  </Container>
</template>
