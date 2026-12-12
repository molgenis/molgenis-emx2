<script setup lang="ts">
import type { IGridVariable } from "../../../types/variableGrid";
import DefinitionList from "../DefinitionList.vue";
import DefinitionListDefinition from "../DefinitionListDefinition.vue";
import DefinitionListTerm from "../DefinitionListTerm.vue";
import Modal from "../Modal.vue";

defineProps<{
  variable?: IGridVariable;
  variableUrl?: string;
}>();

const visible = defineModel<boolean>("visible", { default: false });
</script>

<template>
  <Modal
    v-model:visible="visible"
    type="right"
    :title="variable?.label ?? variable?.name"
    :subtitle="variable && `${variable.name} in ${variable.table.name}`"
  >
    <div v-if="variable" class="p-8 text-title-contrast">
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
