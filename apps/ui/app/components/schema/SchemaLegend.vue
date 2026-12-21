<script setup lang="ts">
import LegendHeader from "../../../../tailwind-components/app/components/legend/Header.vue";
import { anchorId, type IEditorTable } from "../../util/schemaEditorUtils";

defineProps<{
  tables: IEditorTable[];
  ontologies: IEditorTable[];
  activeId?: string;
}>();

const emit = defineEmits<{ goToSection: [id: string] }>();
</script>

<template>
  <nav class="bg-form-legend px-12 py-12" aria-label="Tables and ontologies">
    <section v-if="tables.length" :class="{ 'mb-8': ontologies.length }">
      <h2
        id="schema-legend-tables"
        class="mb-2 uppercase font-display text-heading-2xl text-title-contrast"
      >
        Tables
      </h2>
      <ul class="list-none" aria-labelledby="schema-legend-tables">
        <li v-for="table in tables" :key="table.oldName ?? table.name">
          <LegendHeader
            :id="anchorId(table.name)"
            :label="table.name"
            :isActive="activeId === anchorId(table.name)"
            @goToSection="emit('goToSection', $event)"
          />
          <ul v-if="table.subclasses?.length" class="list-none">
            <li
              v-for="subclass in table.subclasses"
              :key="subclass.oldName ?? subclass.name"
              class="pl-4"
            >
              <LegendHeader
                :id="anchorId(subclass.name)"
                :label="subclass.name"
                :isActive="activeId === anchorId(subclass.name)"
                @goToSection="emit('goToSection', $event)"
              />
            </li>
          </ul>
        </li>
      </ul>
    </section>
    <section v-if="ontologies.length">
      <h2
        id="schema-legend-ontologies"
        class="mb-2 uppercase font-display text-heading-2xl text-title-contrast"
      >
        Ontologies
      </h2>
      <ul class="list-none" aria-labelledby="schema-legend-ontologies">
        <li
          v-for="ontology in ontologies"
          :key="ontology.oldName ?? ontology.name"
        >
          <LegendHeader
            :id="anchorId(ontology.name)"
            :label="ontology.name"
            :isActive="activeId === anchorId(ontology.name)"
            @goToSection="emit('goToSection', $event)"
          />
        </li>
      </ul>
    </section>
  </nav>
</template>
