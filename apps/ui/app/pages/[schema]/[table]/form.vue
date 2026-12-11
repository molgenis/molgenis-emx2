<script setup lang="ts">
import { computed, ref, unref } from "vue";
import { useRoute } from "#app/composables/router";
import { definePageMeta } from "#imports";
import { useHead } from "#app";
import type { IColumn, LegendSection } from "../../../../../metadata-utils/src/types";
import fetchTableMetadata from "../../../../../tailwind-components/app/composables/fetchTableMetadata";
import useForm from "../../../../../tailwind-components/app/composables/useForm";
import { getInitialFormValues } from "../../../../../tailwind-components/app/utils/typeUtils";
import { errorToMessage } from "../../../../../tailwind-components/app/utils/errorToMessage";
import Container from "../../../../../tailwind-components/app/components/Container.vue";
import PageHeader from "../../../../../tailwind-components/app/components/PageHeader.vue";
import Button from "../../../../../tailwind-components/app/components/Button.vue";
import FormField from "../../../../../tailwind-components/app/components/form/FormField.vue";

definePageMeta({ layout: "wide" });

const route = useRoute();
const schemaId = route.params.schema as string;
const tableId = route.params.table as string;
useHead({ title: `${tableId} form - ${schemaId} - Molgenis` });

const metadata = await fetchTableMetadata(schemaId, tableId);
const formValues = ref<Record<string, any>>(getInitialFormValues(metadata));
const form = useForm(metadata, formValues, () => ({}));

const currentStepId = ref<string>("");
const visitedStepIds = ref<Set<string>>(new Set());
const stepMessage = ref<string>("");
const saveError = ref<string>("");
const saved = ref<boolean>(false);
const saving = ref<boolean>(false);

const steps = computed<LegendSection[]>(() =>
  form.sections.value.filter((section) => unref(section.isVisible) !== false)
);

const currentIndex = computed<number>(() => {
  const index = steps.value.findIndex((step) => step.id === currentStepId.value);
  return index >= 0 ? index : 0;
});

const currentStep = computed<LegendSection | undefined>(() => steps.value[currentIndex.value]);
const isLastStep = computed<boolean>(() => currentIndex.value === steps.value.length - 1);

const stepColumn = computed<IColumn | undefined>(() =>
  metadata.columns.find((column) => column.id === currentStep.value?.id)
);

const stepFields = computed<IColumn[]>(() =>
  form.visibleColumns.value.filter(
    (column) => column.section === currentStep.value?.id && column.columnType !== "SECTION"
  )
);

function stepErrors(): string[] {
  return stepFields.value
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
  visitedStepIds.value.add(currentStep.value!.id);
  currentStepId.value = step.id;
  stepMessage.value = "";
  window.scrollTo({ top: 0 });
}

function next() {
  const errors = stepErrors();
  if (errors.length) {
    stepMessage.value = `Check these fields first: ${errors.join(", ")}.`;
    return;
  }
  goTo(currentIndex.value + 1);
}

async function submit() {
  const errors = stepErrors();
  if (errors.length) {
    stepMessage.value = `Check these fields first: ${errors.join(", ")}.`;
    return;
  }
  if (!form.isValid()) {
    const firstWithError = steps.value.findIndex((step) =>
      form.visibleColumns.value.some(
        (column) => column.section === step.id && form.visibleColumnErrors.value[column.id]
      )
    );
    goTo(Math.max(firstWithError, 0));
    stepMessage.value = "Some answers in this step are not complete yet.";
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
  formValues.value = getInitialFormValues(metadata);
  form.values.value = formValues.value;
  saved.value = false;
  visitedStepIds.value = new Set();
  currentStepId.value = steps.value[0]?.id ?? "";
}
</script>

<template>
  <Container>
    <PageHeader :title="metadata.label ?? tableId" align="left" />

    <div v-if="saved" id="poc-form-saved" class="text-title">
      <p class="mb-6 text-heading-xl">Thank you. Your answers are saved.</p>
      <Button type="primary" label="Fill in another one" @click="startAgain" />
    </div>

    <div v-else class="grid grid-cols-[14rem_1fr] gap-10 text-title">
      <ol id="poc-form-steps" class="flex flex-col gap-2">
        <li v-for="(step, index) in steps" :key="step.id">
          <button
            class="text-left w-full px-3 py-2 rounded"
            :class="{
              'bg-button-primary text-button-primary': index === currentIndex,
              'underline': index !== currentIndex && visitedStepIds.has(step.id),
              'opacity-60 cursor-default': index !== currentIndex && !visitedStepIds.has(step.id),
            }"
            :disabled="index !== currentIndex && !visitedStepIds.has(step.id)"
            @click="goTo(index)"
          >
            {{ index + 1 }}. {{ step.id === "mg_top_of_form" ? metadata.label : step.label }}
            <span v-if="unref(step.errorCount)" class="text-invalid">({{ unref(step.errorCount) }})</span>
          </button>
        </li>
      </ol>

      <section class="bg-content rounded p-10">
        <p class="text-body-sm mb-2">Step {{ currentIndex + 1 }} of {{ steps.length }}</p>
        <h2 class="font-display text-heading-4xl mb-2">
          {{ currentStep?.id === "mg_top_of_form" ? metadata.label : currentStep?.label }}
        </h2>
        <p v-if="stepColumn?.description" id="poc-step-intro" class="mb-8">{{ stepColumn.description }}</p>

        <template v-for="column in stepFields" :key="column.id">
          <h3 v-if="column.columnType === 'HEADING'" class="font-display text-heading-2xl pt-6 pb-4">
            {{ column.formLabel ?? column.label }}
          </h3>
          <FormField v-else :form="form" :column="column" />
        </template>

        <p v-if="stepMessage" id="poc-step-message" class="text-invalid mb-4">{{ stepMessage }}</p>
        <p v-if="saveError" class="text-invalid mb-4">{{ saveError }}</p>

        <div class="flex justify-between mt-6">
          <Button type="secondary" label="Back" :disabled="currentIndex === 0" @click="goTo(currentIndex - 1)" />
          <Button v-if="!isLastStep" type="primary" label="Next" @click="next" />
          <Button v-else type="primary" label="Submit" :disabled="saving" @click="submit" />
        </div>
      </section>
    </div>
  </Container>
</template>
