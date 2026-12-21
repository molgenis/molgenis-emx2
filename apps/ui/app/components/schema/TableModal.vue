<script setup lang="ts">
import { computed, ref } from "vue";
import Button from "../../../../tailwind-components/app/components/Button.vue";
import Field from "../../../../tailwind-components/app/components/Field.vue";
import Message from "../../../../tailwind-components/app/components/Message.vue";
import Modal from "../../../../tailwind-components/app/components/Modal.vue";
import { errorToMessage } from "../../../../tailwind-components/app/utils/errorToMessage";
import {
  cloneDeep,
  extendableTableNames,
  fetchSchemaTables,
  parentTableOptions,
  resolveInheritName,
  tableNameError,
  toInheritSchemaName,
  type IEditorSchema,
  type IEditorTable,
} from "../../util/schemaEditorUtils";
import LocalizedTextInput from "./LocalizedTextInput.vue";

const props = defineProps<{
  schema: IEditorSchema;
  schemaNames: string[];
  locales: string[];
  kind: "table" | "ontology";
  table?: IEditorTable;
  rootTable?: IEditorTable;
}>();

const emit = defineEmits<{ apply: [table: IEditorTable] }>();

const visible = defineModel<boolean>("visible", { required: true });

const draft = ref<IEditorTable>(initialDraft());
const selectedRefSchema = ref<string | null>(
  props.table?.inheritSchemaName ?? null
);
const refSchemaTables = ref<IEditorTable[]>([]);
const loadingRefSchema = ref(false);
const refSchemaError = ref("");

const isNew = computed(() => draft.value.oldName === undefined);
const typeLabel = computed(() =>
  props.kind === "ontology"
    ? "ontology"
    : props.rootTable
    ? "subclass"
    : "table"
);
const title = computed(() =>
  props.table
    ? `Edit ${typeLabel.value} ${props.table.name}`
    : `Add ${typeLabel.value}`
);

const inheritOptions = computed(() =>
  props.rootTable
    ? parentTableOptions(props.rootTable, props.table?.name)
    : undefined
);

const canChooseParentSchema = computed(
  () => props.kind === "table" && !props.rootTable && isNew.value
);

const parentTableNames = computed(() =>
  selectedRefSchema.value === props.schema.name
    ? extendableTableNames(props.schema.tables)
    : refSchemaTables.value
        .filter((table) => table.tableType !== "ONTOLOGIES")
        .map((table) => table.name)
);

const nameError = computed(() =>
  tableNameError(props.schema, draft.value.name, props.table?.name)
);

const parentTableError = computed(() =>
  canChooseParentSchema.value &&
  selectedRefSchema.value &&
  !draft.value.inheritName
    ? "Select the table to extend, or clear the schema"
    : undefined
);

const canApply = computed(
  () =>
    !nameError.value &&
    !parentTableError.value &&
    (!inheritOptions.value || !!draft.value.inheritName)
);

function initialDraft(): IEditorTable {
  const table: IEditorTable = props.table
    ? cloneDeep(props.table)
    : {
        name: "",
        columns: [],
        tableType: props.kind === "ontology" ? "ONTOLOGIES" : "DATA",
      };
  const options = props.rootTable
    ? parentTableOptions(props.rootTable, props.table?.name)
    : undefined;
  if (options) {
    table.inheritName = resolveInheritName(table.inheritName, options);
  }
  return table;
}

async function onRefSchemaChange(value: unknown) {
  selectedRefSchema.value = typeof value === "string" && value ? value : null;
  draft.value.inheritName = undefined;
  refSchemaTables.value = [];
  refSchemaError.value = "";
  if (
    !selectedRefSchema.value ||
    selectedRefSchema.value === props.schema.name
  ) {
    return;
  }
  const requested = selectedRefSchema.value;
  loadingRefSchema.value = true;
  try {
    const tables = await fetchSchemaTables(requested);
    if (selectedRefSchema.value === requested) {
      refSchemaTables.value = tables;
    }
  } catch (error) {
    refSchemaError.value = errorToMessage(
      error,
      `Could not load the tables of schema '${requested}'`
    );
  } finally {
    loadingRefSchema.value = false;
  }
}

function apply() {
  if (!canApply.value) {
    return;
  }
  const table = cloneDeep(draft.value);
  table.name = table.name.trim();
  if (canChooseParentSchema.value) {
    const inheritSchemaName = toInheritSchemaName(
      selectedRefSchema.value,
      props.schema.name
    );
    if (inheritSchemaName) {
      table.inheritSchemaName = inheritSchemaName;
    } else {
      delete table.inheritSchemaName;
    }
    if (!table.inheritName) {
      delete table.inheritName;
    }
  }
  emit("apply", table);
  visible.value = false;
}
</script>

<template>
  <Modal v-model:visible="visible" :title="title" max-width="max-w-3xl">
    <div class="flex flex-col gap-8 p-8">
      <Message v-if="draft.drop" id="table-modal-dropped">
        <span class="ml-2"> This {{ typeLabel }} is marked for deletion. </span>
      </Message>
      <Field
        id="table-modal-name"
        type="STRING"
        label="Name"
        required
        v-model="draft.name"
        :invalid="!!nameError"
        :errorMessage="nameError"
      />
      <LocalizedTextInput
        id="table-modal-label"
        label="Label"
        :locales="locales"
        v-model="draft.labels"
      />
      <LocalizedTextInput
        id="table-modal-description"
        label="Description"
        :locales="locales"
        v-model="draft.descriptions"
      />
      <Field
        v-if="inheritOptions"
        id="table-modal-extends"
        type="ENUM"
        label="Extends table"
        description="Can not be changed after the subclass is saved."
        required
        :disabled="!isNew"
        :allowedValues="inheritOptions"
        v-model="draft.inheritName"
      />
      <template v-if="canChooseParentSchema">
        <Field
          id="table-modal-extends-schema"
          type="ENUM"
          label="Extend a table from schema"
          description="Optional. Select a schema to extend one of its tables. Can not be changed after the table is saved."
          :allowedValues="schemaNames"
          :modelValue="selectedRefSchema"
          @update:modelValue="onRefSchemaChange"
        />
        <p v-if="loadingRefSchema" class="text-title-contrast">
          Loading tables of schema '{{ selectedRefSchema }}'...
        </p>
        <Message
          v-else-if="refSchemaError"
          id="table-modal-ref-schema-error"
          invalid
        >
          <span class="ml-2">{{ refSchemaError }}</span>
        </Message>
        <Field
          v-else-if="selectedRefSchema"
          id="table-modal-extends-table"
          type="ENUM"
          label="Extends table"
          required
          :allowedValues="parentTableNames"
          v-model="draft.inheritName"
          :invalid="!!parentTableError"
          :errorMessage="parentTableError"
        />
      </template>
      <Field
        id="table-modal-semantics"
        type="STRING_ARRAY"
        label="Semantics"
        description="Ontology terms (IRIs) that describe this table."
        v-model="draft.semantics"
      />
    </div>
    <template #footer>
      <div class="flex justify-end gap-4 h-modal-footer items-center">
        <Button
          id="table-modal-cancel"
          type="secondary"
          @click="visible = false"
        >
          Cancel
        </Button>
        <Button
          id="table-modal-apply"
          type="primary"
          :disabled="!canApply"
          @click="apply"
        >
          Apply
        </Button>
      </div>
    </template>
  </Modal>
</template>
