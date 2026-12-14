<template>
  <nav class="bg-form-legend px-12 py-18 mb-18" aria-label="Section navigation">
    <slot name="title" />
    <ul class="list-none">
      <li v-for="(section, index) in visibleSections" :key="section.id">
        <LegendHeader
          :id="section.id"
          :label="section.label"
          :isActive="section.isActive || (noSectionsActive && index === 0)"
          :errorCount="section.errorCount"
          @goToSection="emit('goToSection', $event)"
        />
        <ul v-for="header in section.headers" class="list-none">
          <li class="pl-4">
            <LegendHeader
              :id="header.id"
              :label="header.label"
              :isActive="header.isActive"
              :errorCount="header.errorCount"
              @goToSection="emit('goToSection', $event)"
            ></LegendHeader>
          </li>
        </ul>
      </li>
    </ul>
  </nav>
</template>

<script lang="ts" setup>
import type {
  LegendHeading,
  LegendSection,
} from "../../../metadata-utils/src/types";
import { computed, unref } from "vue";
import LegendHeader from "./legend/Header.vue";

const props = defineProps<{
  sections: LegendSection[];
}>();
const emit = defineEmits(["goToSection"]);

// sections may hold refs (plain arrays) or already-unwrapped values (reactive arrays)
function resolve(item: LegendSection | LegendHeading) {
  return {
    id: item.id,
    label: item.label,
    errorCount: unref(item.errorCount),
    isActive: unref(item.isActive) === true,
    isVisible: unref(item.isVisible) !== false,
  };
}

const visibleSections = computed(() =>
  props.sections
    .filter((section) => unref(section.isVisible) !== false)
    .map((section) => ({
      ...resolve(section),
      headers: section.headers
        .map(resolve)
        .filter((header) => header.isVisible),
    }))
);

const noSectionsActive = computed(
  () =>
    !visibleSections.value.some(
      (section) =>
        section.isActive || section.headers.some((header) => header.isActive)
    )
);
</script>
