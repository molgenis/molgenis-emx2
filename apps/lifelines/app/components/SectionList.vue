<script setup lang="ts">
import { ref, useId } from "vue";
import Button from "../../../tailwind-components/app/components/Button.vue";
import type { SectionGroup } from "../utils/groupBySection";
import type { SectionSelection } from "../utils/variableFilter";

defineProps<{
  sections: SectionGroup[];
}>();

const selected = defineModel<SectionSelection | null>({ required: true });

const id = useId();
const openSection = ref<string | null>(null);

function toggleSection(section: string) {
  openSection.value = openSection.value === section ? null : section;
}

function toOptions({ name, subsections }: SectionGroup) {
  return [
    { label: `All of ${name}`, selection: { type: "section", name } },
    ...subsections.map((subsection) => ({
      label: subsection,
      selection: { type: "subsection", name: subsection },
    })),
  ] as { label: string; selection: SectionSelection }[];
}

function isSelected({ type, name }: SectionSelection) {
  return selected.value?.type === type && selected.value.name === name;
}

function toggleSelection(selection: SectionSelection) {
  selected.value = isSelected(selection) ? null : selection;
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
        <li
          v-for="{ label, selection } in toOptions(section)"
          :key="`${selection.type}-${selection.name}`"
        >
          <Button
            type="text"
            size="small"
            class="w-full justify-between text-left"
            :class="{ 'font-bold': isSelected(selection) }"
            :iconPosition="isSelected(selection) ? 'right' : 'left'"
            :icon="isSelected(selection) ? 'check' : undefined"
            :label="label"
            :aria-pressed="isSelected(selection)"
            @click="toggleSelection(selection)"
          />
        </li>
      </ul>
    </li>
  </ul>
</template>
