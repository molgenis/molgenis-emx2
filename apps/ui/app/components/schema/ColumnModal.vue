<script setup lang="ts">
import { computed, ref, watch } from "vue";
import Button from "../../../../tailwind-components/app/components/Button.vue";
import Field from "../../../../tailwind-components/app/components/Field.vue";
import Message from "../../../../tailwind-components/app/components/Message.vue";
import Modal from "../../../../tailwind-components/app/components/Modal.vue";
import { errorToMessage } from "../../../../tailwind-components/app/utils/errorToMessage";
import {
  CASCADE_DELETE_COLUMN_TYPES,
  cloneDeep,
  COLUMN_TYPES,
  columnNameError,
  ENUM_COLUMN_TYPES,
  fetchSchemaTables,
  isReadonly,
  isRequired,
  REF_COLUMN_TYPES,
  REF_LINK_COLUMN_TYPES,
  refBackCandidates,
  refLinkCandidates,
  refSchemaTableOptions,
  refTableOptions,
  withSubclasses,
  type IEditorColumn,
  type IEditorSchema,
  type IEditorTable,
} from "../../util/schemaEditorUtils";
import LocalizedTextInput from "./LocalizedTextInput.vue";

type RequiredMode = "yes" | "no" | "condition";

const REQUIRED_OPTIONS = [
  { value: "yes", label: "Yes" },
  { value: "no", label: "No" },
  { value: "condition", label: "When a condition is true" },
];
const KEY_OPTIONS = Array.from({ length: 10 }, (_, index) => `${index + 1}`);

const props = defineProps<{
  schema: IEditorSchema;
  schemaNames: string[];
  locales: string[];
  rootTable: IEditorTable;
  column?: IEditorColumn;
  ownerTable?: string;
}>();

const emit = defineEmits<{ apply: [column: IEditorColumn] }>();

const visible = defineModel<boolean>("visible", { required: true });

const draft = ref<IEditorColumn>(
  props.column
    ? cloneDeep(props.column)
    : {
        name: "",
        table: props.ownerTable ?? props.rootTable.name,
        columnType: "STRING",
      }
);
const requiredMode = ref<RequiredMode>(initialRequiredMode());
const requiredCondition = ref<string>(
  requiredMode.value === "condition" ? String(draft.value.required) : ""
);
const refSchemaTables = ref<IEditorTable[]>([]);
const loadingRefSchema = ref(false);
const refSchemaError = ref("");

const isNew = computed(() => draft.value.oldName === undefined);
const title = computed(() =>
  props.column
    ? `Edit column ${props.column.name}`
    : `Add column to ${draft.value.table}`
);
const columnType = computed(() => draft.value.columnType);
const isRef = computed(() => REF_COLUMN_TYPES.includes(columnType.value));
const isEnum = computed(() => ENUM_COLUMN_TYPES.includes(columnType.value));
const isAutoId = computed(() => columnType.value === "AUTO_ID");
const isEditable = computed(
  () =>
    !draft.value.computed && !isAutoId.value && columnType.value !== "HEADING"
);

const ownerTableNames = computed(() =>
  withSubclasses(props.rootTable).map((table) => table.name)
);

const usesOtherSchema = computed(
  () =>
    !!draft.value.refSchemaName &&
    draft.value.refSchemaName !== props.schema.name
);

const refTableNames = computed(() =>
  usesOtherSchema.value
    ? refSchemaTableOptions(refSchemaTables.value, columnType.value)
    : refTableOptions(
        props.schema.tables,
        props.schema.ontologies,
        columnType.value
      )
);

const refLinkNames = computed(() =>
  refLinkCandidates(props.rootTable, props.column?.name)
);

const refBackNames = computed(() =>
  refBackCandidates(
    usesOtherSchema.value ? refSchemaTables.value : props.schema.tables,
    draft.value.refTableName,
    [draft.value.table, props.rootTable.name]
  )
);

const nameError = computed(() =>
  columnNameError(props.rootTable, draft.value.name, props.column?.name)
);

const refTableError = computed(() =>
  isRef.value && !draft.value.refTableName
    ? "Select the table this column refers to"
    : undefined
);

const canApply = computed(() => !nameError.value && !refTableError.value);

const keyValue = computed<string | null>({
  get: () => (draft.value.key ? String(draft.value.key) : null),
  set: (value) => {
    if (value) {
      draft.value.key = Number(value);
    } else {
      delete draft.value.key;
    }
  },
});

const readonlyValue = computed<boolean>({
  get: () => isReadonly(draft.value),
  set: (value) => {
    draft.value.readonly = value;
  },
});

const cascadeDeleteValue = computed<boolean>({
  get: () => draft.value.cascadeDelete === true,
  set: (value) => {
    draft.value.cascadeDelete = value;
  },
});

watch(
  () => draft.value.refSchemaName,
  (refSchemaName) => loadRefSchema(refSchemaName),
  { immediate: true }
);

function initialRequiredMode(): RequiredMode {
  const required = props.column?.required;
  if (required === undefined || required === false || required === "false") {
    return "no";
  }
  return isRequired(props.column!) ? "yes" : "condition";
}

async function loadRefSchema(refSchemaName: string | undefined) {
  refSchemaTables.value = [];
  refSchemaError.value = "";
  if (!refSchemaName || refSchemaName === props.schema.name) {
    return;
  }
  loadingRefSchema.value = true;
  try {
    const tables = await fetchSchemaTables(refSchemaName);
    if (draft.value.refSchemaName === refSchemaName) {
      refSchemaTables.value = tables;
    }
  } catch (error) {
    refSchemaError.value = errorToMessage(
      error,
      `Could not load the tables of schema '${refSchemaName}'`
    );
  } finally {
    loadingRefSchema.value = false;
  }
}

function setRefSchema(value: unknown) {
  draft.value.refSchemaName =
    typeof value === "string" && value ? value : undefined;
  draft.value.refTableName = undefined;
}

function requiredValue(): string | boolean {
  if (requiredMode.value === "yes") {
    return true;
  }
  if (requiredMode.value === "condition" && requiredCondition.value.trim()) {
    return requiredCondition.value.trim();
  }
  return false;
}

function apply() {
  if (!canApply.value) {
    return;
  }
  const column = cloneDeep(draft.value);
  column.name = column.name.trim();
  column.required = requiredValue();
  if (!isRef.value) {
    delete column.refSchemaName;
    delete column.refTableName;
    delete column.refLabel;
    delete column.refBackName;
    delete column.refLinkName;
  }
  emit("apply", column);
  visible.value = false;
}
</script>

<template>
  <Modal v-model:visible="visible" :title="title" max-width="max-w-5xl">
    <div class="flex flex-col gap-8 p-8">
      <Message v-if="draft.drop" id="column-modal-dropped">
        <span class="ml-2">This column is marked for deletion.</span>
      </Message>

      <div class="grid gap-8 lg:grid-cols-2">
        <Field
          id="column-modal-name"
          type="STRING"
          label="Name"
          required
          v-model="draft.name"
          :invalid="!!nameError"
          :errorMessage="nameError"
        />
        <Field
          id="column-modal-type"
          type="ENUM"
          label="Column type"
          required
          :allowedValues="[...COLUMN_TYPES]"
          v-model="draft.columnType"
        />
        <LocalizedTextInput
          id="column-modal-label"
          label="Label"
          :locales="locales"
          v-model="draft.labels"
        />
        <LocalizedTextInput
          id="column-modal-description"
          label="Description"
          :locales="locales"
          v-model="draft.descriptions"
        />
        <Field
          v-if="ownerTableNames.length > 1"
          id="column-modal-table"
          type="ENUM"
          label="Available in subclass"
          description="The column is only available in this table and its subclasses. Can not be changed after the column is saved."
          required
          :disabled="!isNew"
          :allowedValues="ownerTableNames"
          v-model="draft.table"
        />
        <Field
          v-if="columnType !== 'HEADING'"
          id="column-modal-key"
          type="ENUM"
          label="Key"
          description="Key 1 is the primary key. Other keys are secondary unique keys."
          :allowedValues="KEY_OPTIONS"
          v-model="keyValue"
        />
      </div>

      <section v-if="isRef" class="grid gap-8 lg:grid-cols-2">
        <Field
          id="column-modal-ref-schema"
          type="ENUM"
          label="Refers to schema"
          description="Optional. Leave empty to refer to a table in this schema."
          :allowedValues="schemaNames"
          :modelValue="draft.refSchemaName ?? null"
          @update:modelValue="setRefSchema"
        />
        <p v-if="loadingRefSchema" class="text-title-contrast">
          Loading tables of schema '{{ draft.refSchemaName }}'...
        </p>
        <Message
          v-else-if="refSchemaError"
          id="column-modal-ref-schema-error"
          invalid
        >
          <span class="ml-2">{{ refSchemaError }}</span>
        </Message>
        <Field
          v-else
          id="column-modal-ref-table"
          type="ENUM"
          label="Refers to table"
          required
          :allowedValues="refTableNames"
          v-model="draft.refTableName"
          :invalid="!!refTableError"
          :errorMessage="refTableError"
        />
        <Field
          id="column-modal-ref-label"
          type="STRING"
          label="Reference label"
          description="Optional. How a referred row is shown, for example '${name}' or '${firstName} ${lastName}'."
          v-model="draft.refLabel"
        />
        <Field
          v-if="columnType === 'REFBACK'"
          id="column-modal-ref-back"
          type="ENUM"
          label="Refers back through column"
          :allowedValues="refBackNames"
          v-model="draft.refBackName"
        />
        <Field
          v-if="
            REF_LINK_COLUMN_TYPES.includes(columnType) &&
            draft.refTableName &&
            refLinkNames.length
          "
          id="column-modal-ref-link"
          type="ENUM"
          label="Reference link"
          description="Optional. Use to define overlapping references, for example 'patient' and 'sample' where the sample also refers to the patient."
          :allowedValues="refLinkNames"
          v-model="draft.refLinkName"
        />
        <Field
          v-if="CASCADE_DELETE_COLUMN_TYPES.includes(columnType)"
          id="column-modal-cascade-delete"
          type="BOOL"
          label="Delete rows when the referred row is deleted"
          description="When yes, deleting a row in the referred table also deletes the rows in this table that refer to it. When no, that delete is blocked while rows still refer to it."
          :showClearButton="false"
          v-model="cascadeDeleteValue"
        />
      </section>

      <Field
        v-if="isEnum"
        id="column-modal-allowed-values"
        type="STRING_ARRAY"
        label="Allowed values"
        description="One value per entry. The order is kept."
        v-model="draft.allowedValues"
      />

      <section v-if="isEditable" class="grid gap-8 lg:grid-cols-2">
        <div class="flex flex-col gap-4">
          <Field
            id="column-modal-required"
            type="RADIO"
            label="Required"
            description="A required field must be filled in. It is not checked while the field is hidden."
            :options="REQUIRED_OPTIONS"
            v-model="requiredMode"
          />
          <Field
            v-if="requiredMode === 'condition'"
            id="column-modal-required-condition"
            type="STRING"
            label="Required when"
            description="A javascript expression, for example: age > 18"
            v-model="requiredCondition"
          />
        </div>
        <Field
          id="column-modal-readonly"
          type="BOOL"
          label="Read-only"
          :showClearButton="false"
          v-model="readonlyValue"
        />
        <Field
          id="column-modal-default-value"
          type="TEXT"
          label="Default value"
          v-model="draft.defaultValue"
        />
        <Field
          id="column-modal-validation"
          type="TEXT"
          label="Validation"
          description="A javascript expression. When it returns false, the expression is shown as the error. When it returns a text, that text is shown. Example: if (name !== 'John') 'name should be John'. It is not checked while the field is hidden."
          v-model="draft.validation"
        />
      </section>

      <div class="grid gap-8 lg:grid-cols-2">
        <Field
          v-if="!isAutoId"
          id="column-modal-visible"
          type="TEXT"
          label="Visible when"
          description="A javascript expression. The field is only shown when it is not null or false. Example: other > 5"
          v-model="draft.visible"
        />
        <Field
          id="column-modal-computed"
          type="TEXT"
          label="Computed"
          :description="
            isAutoId
              ? 'A pattern like pre${mg_autoid}post to add a prefix or postfix. mg_autoid takes format=letters|numbers|mixed and length=number, for example ${mg_autoid(format=letters, length=8)}'
              : 'A javascript expression. When set, the field is read-only and its value is computed with this expression.'
          "
          v-model="draft.computed"
        />
        <Field
          id="column-modal-form-label"
          type="STRING"
          label="Form label"
          description="Optional. The label shown on forms."
          v-model="draft.formLabel"
        />
        <Field
          id="column-modal-semantics"
          type="STRING_ARRAY"
          label="Semantics"
          description="Ontology terms (IRIs) that describe this column."
          v-model="draft.semantics"
        />
      </div>
    </div>
    <template #footer>
      <div class="flex justify-end gap-4 h-modal-footer items-center">
        <Button
          id="column-modal-cancel"
          type="secondary"
          @click="visible = false"
        >
          Cancel
        </Button>
        <Button
          id="column-modal-apply"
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
