<script setup lang="ts">
import type { SelectedSection } from "../utils/selection";

defineProps<{
  sections: SelectedSection[];
}>();
</script>

<template>
  <ul class="flex flex-col gap-7.5">
    <li v-for="section in sections" :key="section.name">
      <h3 class="mb-2.5 font-display text-heading-2xl">{{ section.name }}</h3>
      <ul class="flex flex-col gap-5 pl-5">
        <li v-for="subsection in section.subsections" :key="subsection.name">
          <h4 class="mb-1 font-bold">{{ subsection.name }}</h4>
          <ul class="pl-5 list-disc list-inside">
            <li v-for="variable in subsection.variables" :key="variable.id">
              {{ variable.label }} ({{ variable.assessments.join(", ") }})
            </li>
          </ul>
        </li>
      </ul>
    </li>
  </ul>
</template>
