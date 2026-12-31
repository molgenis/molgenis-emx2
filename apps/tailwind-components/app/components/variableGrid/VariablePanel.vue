<script setup lang="ts">
import { computed } from "vue";
import type { IGridVariable } from "../../../types/variableGrid";
import DefinitionList from "../DefinitionList.vue";
import DefinitionListDefinition from "../DefinitionListDefinition.vue";
import DefinitionListTerm from "../DefinitionListTerm.vue";
import Button from "../Button.vue";
import Modal from "../Modal.vue";

const props = defineProps<{
  variable?: IGridVariable;
  variableUrl?: string;
  parent?: { name: string; label?: string };
  subvariables?: IGridVariable[];
  backTo?: string;
}>();
const emit = defineEmits<{
  select: [variable: IGridVariable];
  back: [];
}>();
const heading = computed(() =>
  props.variable
    ? props.variable.label ?? props.variable.name
    : props.parent?.label ?? props.parent?.name
);
const subheading = computed(() =>
  props.variable
    ? `${props.variable.name} in ${props.variable.table.name}`
    : props.parent?.label
    ? props.parent.name
    : undefined
);

const visible = defineModel<boolean>("visible", { default: false });
</script>

<template>
  <Modal
    v-model:visible="visible"
    type="right"
    :title="heading"
    :subtitle="subheading"
  >
    <div v-if="!variable && parent" class="p-8 text-title-contrast">
      <DefinitionList>
        <DefinitionListTerm
          >Subvariables ({{ subvariables?.length ?? 0 }})</DefinitionListTerm
        >
        <DefinitionListDefinition>
          <ul class="flex flex-col gap-3">
            <li v-for="sub in subvariables" :key="sub.table.name + sub.name">
              <button
                type="button"
                class="flex flex-col items-start text-left text-link hover:underline focus-visible:outline focus-visible:outline-2"
                @click="emit('select', sub)"
              >
                <span>{{ sub.label ?? sub.name }}</span>
                <span class="font-mono text-body-sm text-title-contrast">{{
                  sub.name
                }}</span>
              </button>
            </li>
          </ul>
        </DefinitionListDefinition>
      </DefinitionList>
    </div>
    <div v-else-if="variable" class="p-8 text-title-contrast">
      <Button
        v-if="backTo"
        type="link"
        size="small"
        icon="arrow-left"
        :label="`Back to ${backTo}`"
        class="mb-4"
        @click="emit('back')"
      />
      <a
        v-if="variableUrl"
        :href="variableUrl"
        class="text-link underline hover:text-link-hover focus-visible:outline focus-visible:outline-2"
      >
        Open the variable page
      </a>

      <DefinitionList class="mt-6">
        <template v-if="variable.description">
          <DefinitionListTerm>Description</DefinitionListTerm>
          <DefinitionListDefinition>{{
            variable.description
          }}</DefinitionListDefinition>
        </template>
        <template v-if="variable.originalLanguageDescription">
          <DefinitionListTerm
            >Description in the original language</DefinitionListTerm
          >
          <DefinitionListDefinition>{{
            variable.originalLanguageDescription
          }}</DefinitionListDefinition>
        </template>
        <template v-if="variable.permittedValues?.length">
          <DefinitionListTerm>Permitted values</DefinitionListTerm>
          <DefinitionListDefinition>
            <ul>
              <li v-for="value in variable.permittedValues" :key="value.value">
                {{ value.value }}: {{ value.label }}
              </li>
            </ul>
          </DefinitionListDefinition>
        </template>
        <template v-if="variable.instruments?.length">
          <DefinitionListTerm>Instruments</DefinitionListTerm>
          <DefinitionListDefinition>{{
            variable.instruments.map((i) => i.name).join(", ")
          }}</DefinitionListDefinition>
        </template>
        <template v-if="variable.keywords?.length">
          <DefinitionListTerm>Topics</DefinitionListTerm>
          <DefinitionListDefinition>{{
            variable.keywords.map((k) => k.name).join(", ")
          }}</DefinitionListDefinition>
        </template>
      </DefinitionList>
    </div>
  </Modal>
</template>
