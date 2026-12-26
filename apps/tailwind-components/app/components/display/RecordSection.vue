<script setup lang="ts">
import { useIntersectionObserver } from "@vueuse/core";
import { computed, ref, type ComponentPublicInstance } from "vue";
import type { cellPayload } from "../../../types/types";
import type { RecordLayout, RecordSection } from "../../../types/record";
import type { IRecordList } from "../../../types/recordConfig";
import ContentBlock from "../content/ContentBlock.vue";
import DefinitionList from "../DefinitionList.vue";
import DefinitionListDefinition from "../DefinitionListDefinition.vue";
import DefinitionListTerm from "../DefinitionListTerm.vue";
import ValueEMX2 from "../value/EMX2.vue";
import DisplayRecords from "./Records.vue";

const props = withDefaults(
  defineProps<{
    section: RecordSection;
    layout?: RecordLayout;
    trackInView?: boolean;
    lists?: Record<string, IRecordList>;
  }>(),
  {
    layout: "CARDS",
    trackInView: false,
    lists: () => ({}),
  }
);

const loneField = computed(() =>
  props.section.fields.length === 1 && props.section.label
    ? props.section.fields[0]
    : undefined
);
const singleList = computed(() =>
  loneField.value ? props.lists[loneField.value.id] : undefined
);

const fieldsWithList = computed(() =>
  props.section.fields.map((field) => ({ field, list: props.lists[field.id] }))
);

const wrapper = computed(() =>
  props.layout === "CARDS" ? ContentBlock : "div"
);

const emit = defineEmits<{
  (e: "valueClick", payload: cellPayload): void;
  (e: "inView"): void;
}>();

const TOP_FIFTH_OF_VIEWPORT = {
  root: null,
  rootMargin: "0px 0px -80% 0px",
  threshold: 0,
};

const root = ref<ComponentPublicInstance | null>(null);
const trackedSection = computed(() => (props.trackInView ? root.value : null));

useIntersectionObserver(
  trackedSection,
  ([entry]) => {
    if (entry?.isIntersecting) {
      emit("inView");
    }
  },
  TOP_FIFTH_OF_VIEWPORT
);
</script>

<template>
  <component :is="wrapper" ref="root" :id="section.id" class="scroll-mt-7.5">
    <h2
      v-if="section.label && section.kind === 'section'"
      class="mb-5 uppercase text-heading-4xl font-display"
    >
      {{ section.label }}
    </h2>
    <h3 v-else-if="section.label" class="mb-5 text-heading-4xl font-display">
      {{ section.label }}
    </h3>

    <DisplayRecords
      v-if="singleList"
      v-bind="singleList"
      @valueClick="$emit('valueClick', $event)"
    />
    <div v-else-if="loneField">
      <slot name="value" :field="loneField">
        <ValueEMX2
          :metadata="loneField.metadata"
          :data="loneField.value"
          @valueClick="$emit('valueClick', $event)"
        />
      </slot>
    </div>
    <DefinitionList v-else :compact="false">
      <template v-for="{ field, list } in fieldsWithList" :key="field.id">
        <DefinitionListTerm>
          <span>{{ field.label }}</span>
        </DefinitionListTerm>
        <DefinitionListDefinition>
          <DisplayRecords
            v-if="list"
            v-bind="list"
            @valueClick="$emit('valueClick', $event)"
          />
          <slot v-else name="value" :field="field">
            <ValueEMX2
              :metadata="field.metadata"
              :data="field.value"
              @valueClick="$emit('valueClick', $event)"
            />
          </slot>
        </DefinitionListDefinition>
      </template>
    </DefinitionList>
  </component>
</template>
