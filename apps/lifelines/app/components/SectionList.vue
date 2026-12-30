<script setup lang="ts">
import { ref, useId } from "vue";
import Button from "../../../tailwind-components/app/components/Button.vue";
import type { SectionGroup } from "../utils/groupBySection";

defineProps<{
  sections: SectionGroup[];
}>();

const selectedSubsection = defineModel<string | null>("selectedSubsection", {
  required: true,
});

const id = useId();
const openSection = ref<string | null>(null);

function toggleSection(section: string) {
  openSection.value = openSection.value === section ? null : section;
}

function toggleSubsection(subsection: string) {
  selectedSubsection.value =
    selectedSubsection.value === subsection ? null : subsection;
}
</script>

<template>
  <ul>
    <li v-for="(section, index) in sections" :key="section.name">
      <Button
        type="text"
        size="small"
        class="w-full justify-between text-left"
        iconPosition="right"
        :icon="openSection === section.name ? 'caret-up' : 'caret-down'"
        :label="section.name"
        :aria-expanded="openSection === section.name"
        :aria-controls="`${id}-section-${index}`"
        @click="toggleSection(section.name)"
      />
      <ul
        v-show="openSection === section.name"
        :id="`${id}-section-${index}`"
        class="mb-2.5 pl-5"
      >
        <li v-for="subsection in section.subsections" :key="subsection">
          <Button
            type="text"
            size="small"
            class="w-full justify-between text-left"
            :class="{ 'font-bold': selectedSubsection === subsection }"
            :iconPosition="selectedSubsection === subsection ? 'right' : 'left'"
            :icon="selectedSubsection === subsection ? 'check' : undefined"
            :label="subsection"
            :aria-pressed="selectedSubsection === subsection"
            @click="toggleSubsection(subsection)"
          />
        </li>
      </ul>
    </li>
  </ul>
</template>
