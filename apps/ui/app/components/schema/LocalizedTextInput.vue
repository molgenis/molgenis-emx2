<script setup lang="ts">
import Field from "../../../../tailwind-components/app/components/Field.vue";
import type { ILocalizedValue } from "../../util/schemaEditorUtils";

const props = defineProps<{
  id: string;
  label: string;
  locales: string[];
  description?: string;
}>();

const modelValue = defineModel<ILocalizedValue[] | undefined>();

function valueFor(locale: string): string {
  return (
    modelValue.value?.find((entry) => entry.locale === locale)?.value ?? ""
  );
}

function setValue(locale: string, value: unknown) {
  const others = (modelValue.value ?? []).filter(
    (entry) => entry.locale !== locale
  );
  const text = typeof value === "string" ? value : "";
  modelValue.value = text ? [...others, { locale, value: text }] : others;
}

function labelFor(locale: string): string {
  return props.locales.length > 1 ? `${props.label} (${locale})` : props.label;
}
</script>

<template>
  <div class="flex flex-col gap-4">
    <Field
      v-for="locale in locales"
      :key="locale"
      :id="`${id}-${locale}`"
      type="STRING"
      :label="labelFor(locale)"
      :description="description"
      :modelValue="valueFor(locale)"
      @update:modelValue="setValue(locale, $event)"
    />
  </div>
</template>
