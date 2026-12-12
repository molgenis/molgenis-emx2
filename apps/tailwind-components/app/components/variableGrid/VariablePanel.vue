<script setup lang="ts">
import { useId } from "vue";
import type { IGridVariable } from "../../../types/variableGrid";
import SideModal from "../SideModal.vue";

defineProps<{
  show: boolean;
  variable?: IGridVariable;
  variableUrl?: string;
}>();

const emit = defineEmits<{ close: [] }>();
const headingId = useId();
</script>

<template>
  <SideModal
    :show="show"
    slideInRight
    :fullScreen="false"
    :includeFooter="false"
    type="light"
    @close="emit('close')"
  >
    <div
      v-if="variable"
      role="dialog"
      :aria-labelledby="headingId"
      class="min-h-[calc(100vh-4rem)] bg-modal p-8 text-title-contrast"
    >
      <h2 :id="headingId" class="pr-12 font-display text-heading-3xl">
        {{ variable.label ?? variable.name }}
      </h2>
      <p class="mt-1 text-body-sm">
        {{ variable.name }} in {{ variable.table.name }}
      </p>

      <p v-if="variableUrl" class="mt-4">
        <a
          :href="variableUrl"
          class="text-link underline hover:text-link-hover focus-visible:outline focus-visible:outline-2"
        >
          Open the variable page
        </a>
      </p>

      <dl class="mt-6 flex flex-col gap-4">
        <div v-if="variable.description">
          <dt class="font-bold text-record-label">Description</dt>
          <dd class="text-record-value">{{ variable.description }}</dd>
        </div>
        <div v-if="variable.originalLanguageDescription">
          <dt class="font-bold text-record-label">
            Description in the original language
          </dt>
          <dd class="text-record-value">
            {{ variable.originalLanguageDescription }}
          </dd>
        </div>
        <div v-if="variable.permittedValues?.length">
          <dt class="font-bold text-record-label">Permitted values</dt>
          <dd>
            <ul class="text-record-value">
              <li v-for="value in variable.permittedValues" :key="value.value">
                {{ value.value }}: {{ value.label }}
              </li>
            </ul>
          </dd>
        </div>
        <div v-if="variable.instruments?.length">
          <dt class="font-bold text-record-label">Instruments</dt>
          <dd class="text-record-value">
            {{ variable.instruments.map((i) => i.name).join(", ") }}
          </dd>
        </div>
        <div v-if="variable.keywords?.length">
          <dt class="font-bold text-record-label">Topics</dt>
          <dd class="text-record-value">
            {{ variable.keywords.map((k) => k.name).join(", ") }}
          </dd>
        </div>
      </dl>
    </div>
  </SideModal>
</template>
