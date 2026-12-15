<script setup lang="ts">
import { computed, ref, unref } from "vue";
import { useRoute } from "#app/composables/router";
import { definePageMeta } from "#imports";
import { useHead } from "#app";
import type { IColumn } from "../../../../../metadata-utils/src/types";
import fetchTableMetadata from "../../../../../tailwind-components/app/composables/fetchTableMetadata";
import fetchGraphql from "../../../../../tailwind-components/app/composables/fetchGraphql";
import useForm from "../../../../../tailwind-components/app/composables/useForm";
import { getInitialFormValues } from "../../../../../tailwind-components/app/utils/typeUtils";
import { errorToMessage } from "../../../../../tailwind-components/app/utils/errorToMessage";
import Container from "../../../../../tailwind-components/app/components/Container.vue";
import PageHeader from "../../../../../tailwind-components/app/components/PageHeader.vue";
import Button from "../../../../../tailwind-components/app/components/Button.vue";
import FormField from "../../../../../tailwind-components/app/components/form/FormField.vue";
import {
  EXAMPLE_DEFINITION,
  FORM_SETTING,
  parseFormDefinition,
  type IFormDefinition,
} from "../../../util/poc/formDefinition";
import { evaluate, toJavaScript } from "../../../util/poc/formExpression";

definePageMeta({ layout: "wide" });

interface IStepField {
  column: IColumn;
  hiddenByForm: boolean;
}

interface IStepView {
  id: string;
  title: string;
  intro?: string;
  visible: boolean;
  fields: IStepField[];
}

const route = useRoute();
const schemaId = route.params.schema as string;
const tableId = route.params.table as string;
const editMode = route.query.edit !== undefined;
useHead({ title: `${tableId} form - ${schemaId} - Molgenis` });

const metadata = await fetchTableMetadata(schemaId, tableId);
const formValues = ref<Record<string, any>>(getInitialFormValues(metadata));
const form = useForm(metadata, formValues, () => ({}));

const savedDefinitionText = ref<string>(await fetchDefinitionText());
const definitionText = ref<string>(
  savedDefinitionText.value || (editMode ? EXAMPLE_DEFINITION : "")
);
const definitionMessage = ref<string>("");

const parsed = computed(() =>
  definitionText.value.trim()
    ? parseFormDefinition(definitionText.value, metadata)
    : undefined
);
const definition = computed<IFormDefinition | undefined>(() =>
  parsed.value && parsed.value.errors.length === 0
    ? parsed.value.definition
    : undefined
);

const currentStepId = ref<string>("");
const visitedStepIds = ref<Set<string>>(new Set());
const stepMessage = ref<string>("");
const saveError = ref<string>("");
const saved = ref<boolean>(false);
const saving = ref<boolean>(false);

async function fetchDefinitionText(): Promise<string> {
  const data = await fetchGraphql(
    schemaId,
    "{_schema{tables{id settings{key value}}}}",
    {}
  );
  const table = data._schema.tables.find(
    (candidate: { id: string }) => candidate.id === tableId
  );
  return (
    table?.settings?.find(
      (setting: { key: string }) => setting.key === FORM_SETTING
    )?.value ?? ""
  );
}

async function saveDefinition() {
  definitionMessage.value = "";
  try {
    await fetchGraphql(
      schemaId,
      "mutation($settings:[MolgenisSettingsInput]){change(settings:$settings){message}}",
      {
        settings: [{ tableId, key: FORM_SETTING, value: definitionText.value }],
      }
    );
    savedDefinitionText.value = definitionText.value;
    definitionMessage.value = "The form definition is saved.";
  } catch (error) {
    definitionMessage.value = `Could not save the form definition: ${
      (error as Error).message
    }`;
  }
}

function isModelVisible(column: IColumn): boolean {
  return form.visibleColumns.value.some((visible) => visible.id === column.id);
}

function stepsFromSections(): IStepView[] {
  return form.sections.value.map((section) => {
    const sectionColumn = metadata.columns.find(
      (column) => column.id === section.id
    );
    return {
      id: section.id,
      title: section.id === "mg_top_of_form" ? metadata.label : section.label,
      intro: sectionColumn?.description,
      visible: unref(section.isVisible) !== false,
      fields: form.visibleColumns.value
        .filter(
          (column) =>
            column.section === section.id && column.columnType !== "SECTION"
        )
        .map((column) => ({ column, hiddenByForm: false })),
    };
  });
}

function stepsFromDefinition(formDefinition: IFormDefinition): IStepView[] {
  const values = form.values.value as Record<string, unknown>;
  return formDefinition.steps.map((step, index) => {
    const stepVisible = !step.showIf || evaluate(step.showIf, values);
    const fields = step.fields.map((field) => {
      const column = metadata.columns.find(
        (candidate) => candidate.id === field.id
      )!;
      const hiddenByForm =
        !stepVisible || (!!field.showIf && !evaluate(field.showIf, values));
      return {
        column: {
          ...column,
          formLabel: field.label ?? column.formLabel,
          description: field.help ?? column.description,
        },
        hiddenByForm,
      };
    });
    return {
      id: `step-${index}`,
      title: step.title,
      intro: step.intro,
      visible:
        stepVisible &&
        fields.some(
          (field) => !field.hiddenByForm && isModelVisible(field.column)
        ),
      fields: fields.filter((field) => isModelVisible(field.column)),
    };
  });
}

const allSteps = computed<IStepView[]>(() =>
  definition.value ? stepsFromDefinition(definition.value) : stepsFromSections()
);
const steps = computed<IStepView[]>(() =>
  allSteps.value.filter((step) => step.visible)
);

const currentIndex = computed<number>(() => {
  const index = steps.value.findIndex(
    (step) => step.id === currentStepId.value
  );
  return index >= 0 ? index : 0;
});
const currentStep = computed<IStepView | undefined>(
  () => steps.value[currentIndex.value]
);
const isLastStep = computed<boolean>(
  () => currentIndex.value === steps.value.length - 1
);
const shownFields = computed<IStepField[]>(
  () => currentStep.value?.fields.filter((field) => !field.hiddenByForm) ?? []
);

function errorCount(step: IStepView): number {
  return step.fields.filter(
    (field) =>
      !field.hiddenByForm && form.visibleColumnErrors.value[field.column.id]
  ).length;
}

function stepErrors(): string[] {
  return shownFields.value
    .map((field) => field.column)
    .filter((column) => column.columnType !== "HEADING")
    .filter((column) => {
      form.onBlurColumn(column);
      return !!form.visibleColumnErrors.value[column.id];
    })
    .map((column) => column.formLabel ?? column.label);
}

function goTo(index: number) {
  const step = steps.value[index];
  if (!step) return;
  if (currentStep.value) visitedStepIds.value.add(currentStep.value.id);
  currentStepId.value = step.id;
  stepMessage.value = "";
}

function next() {
  const errors = stepErrors();
  if (errors.length) {
    stepMessage.value = `Check these fields first: ${errors.join(", ")}.`;
    return;
  }
  goTo(currentIndex.value + 1);
}

/** Fields that the form definition hides lose their value, as the server does for `visible`. */
function clearFieldsHiddenByForm() {
  for (const step of allSteps.value) {
    for (const field of step.fields) {
      if (field.hiddenByForm) form.values.value[field.column.id] = null;
    }
  }
}

async function submit() {
  const errors = stepErrors();
  if (errors.length) {
    stepMessage.value = `Check these fields first: ${errors.join(", ")}.`;
    return;
  }
  clearFieldsHiddenByForm();
  if (!form.isValid()) {
    const invalid = Object.keys(form.visibleColumnErrors.value);
    const stepIndex = steps.value.findIndex((step) =>
      step.fields.some(
        (field) => !field.hiddenByForm && invalid.includes(field.column.id)
      )
    );
    if (stepIndex >= 0) {
      goTo(stepIndex);
      stepMessage.value = "Some answers in this step are not complete yet.";
    } else {
      stepMessage.value = `The answers cannot be saved, because these fields are required but not in the form: ${invalid.join(
        ", "
      )}. Ask the datamanager to fix the form.`;
    }
    return;
  }
  saving.value = true;
  saveError.value = "";
  try {
    await form.insertInto();
    saved.value = true;
  } catch (error) {
    saveError.value = errorToMessage(error, "Your answers could not be saved.");
  }
  saving.value = false;
}

function startAgain() {
  const initial = getInitialFormValues(metadata);
  for (const key of Object.keys(form.values.value))
    delete form.values.value[key];
  Object.assign(form.values.value, initial);
  saved.value = false;
  visitedStepIds.value = new Set();
  currentStepId.value = steps.value[0]?.id ?? "";
}

const serverEquivalents = computed<string[]>(() =>
  (definition.value?.steps ?? []).flatMap((step) => [
    ...(step.showIf ? [`${step.title}: ${toJavaScript(step.showIf)}`] : []),
    ...step.fields
      .filter((field) => field.showIf)
      .map((field) => `${field.id}: ${toJavaScript(field.showIf!)}`),
  ])
);
</script>

<template>
  <Container :wide="editMode">
    <PageHeader
      :title="definition?.title ?? metadata.label ?? tableId"
      align="left"
    />

    <div
      :class="editMode ? 'grid grid-cols-[minmax(24rem,2fr)_3fr] gap-8' : ''"
    >
      <section v-if="editMode" id="poc-definition-editor" class="text-title">
        <h2 class="font-display text-heading-3xl mb-2">Form definition</h2>
        <p class="text-body-sm mb-2">
          Steps, conditions and help texts on top of the data model. The preview
          on the right updates while you type.
        </p>
        <textarea
          v-model="definitionText"
          id="poc-definition-text"
          class="w-full h-[28rem] font-mono text-body-sm border rounded p-3 text-black"
          spellcheck="false"
        />
        <ul
          v-if="parsed?.errors.length"
          id="poc-definition-errors"
          class="text-invalid my-2"
        >
          <li v-for="(problem, index) in parsed.errors" :key="index">
            <span v-if="problem.line">Line {{ problem.line }}: </span
            >{{ problem.message }}
          </li>
        </ul>
        <ul
          v-if="parsed?.warnings.length"
          id="poc-definition-warnings"
          class="text-title my-2"
        >
          <li v-for="(problem, index) in parsed.warnings" :key="index">
            ⚠ {{ problem.message }}
          </li>
        </ul>
        <p
          v-if="parsed && !parsed.errors.length && !parsed.warnings.length"
          class="text-valid my-2"
        >
          No problems found.
        </p>
        <div class="flex gap-4 my-4">
          <Button
            type="primary"
            size="small"
            label="Save definition"
            :disabled="
              !!parsed?.errors.length || definitionText === savedDefinitionText
            "
            @click="saveDefinition"
          />
          <Button
            type="secondary"
            size="small"
            label="Use example"
            @click="definitionText = EXAMPLE_DEFINITION"
          />
        </div>
        <p v-if="definitionMessage" id="poc-definition-message">
          {{ definitionMessage }}
        </p>
        <details v-if="serverEquivalents.length" class="text-body-sm mt-4">
          <summary>Conditions as EMX2 expressions (for the server)</summary>
          <ul class="font-mono">
            <li v-for="line in serverEquivalents" :key="line">{{ line }}</li>
          </ul>
        </details>
      </section>

      <div>
        <div v-if="saved" id="poc-form-saved" class="text-title">
          <p class="mb-6 text-heading-xl">Thank you. Your answers are saved.</p>
          <Button
            type="primary"
            label="Fill in another one"
            @click="startAgain"
          />
        </div>

        <div v-else class="grid grid-cols-[12rem_1fr] gap-8 text-title">
          <ol id="poc-form-steps" class="flex flex-col gap-2">
            <li v-for="(step, index) in steps" :key="step.id">
              <button
                class="text-left w-full px-3 py-2 rounded"
                :class="{
                  'bg-button-primary text-button-primary':
                    index === currentIndex,
                  underline:
                    index !== currentIndex && visitedStepIds.has(step.id),
                  'opacity-60 cursor-default':
                    index !== currentIndex && !visitedStepIds.has(step.id),
                }"
                :disabled="
                  index !== currentIndex && !visitedStepIds.has(step.id)
                "
                @click="goTo(index)"
              >
                {{ index + 1 }}. {{ step.title }}
                <span v-if="errorCount(step)">({{ errorCount(step) }})</span>
              </button>
            </li>
          </ol>

          <section class="bg-content rounded p-10">
            <p class="text-body-sm mb-2">
              Step {{ currentIndex + 1 }} of {{ steps.length }}
            </p>
            <h2 class="font-display text-heading-4xl mb-2">
              {{ currentStep?.title }}
            </h2>
            <p v-if="currentStep?.intro" id="poc-step-intro" class="mb-8">
              {{ currentStep.intro }}
            </p>

            <template v-for="field in shownFields" :key="field.column.id">
              <h3
                v-if="field.column.columnType === 'HEADING'"
                class="font-display text-heading-2xl pt-6 pb-4"
              >
                {{ field.column.formLabel ?? field.column.label }}
              </h3>
              <FormField v-else :form="form" :column="field.column" />
            </template>

            <p
              v-if="stepMessage"
              id="poc-step-message"
              class="text-invalid mb-4"
            >
              {{ stepMessage }}
            </p>
            <p v-if="saveError" class="text-invalid mb-4">{{ saveError }}</p>

            <div class="flex justify-between mt-6">
              <Button
                type="secondary"
                label="Back"
                :disabled="currentIndex === 0"
                @click="goTo(currentIndex - 1)"
              />
              <Button
                v-if="!isLastStep"
                type="primary"
                label="Next"
                @click="next"
              />
              <Button
                v-else
                type="primary"
                label="Submit"
                :disabled="saving || editMode"
                @click="submit"
              />
            </div>
          </section>
        </div>
      </div>
    </div>
  </Container>
</template>
