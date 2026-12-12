<script setup lang="ts">
import type { IFacetOption } from "../../../types/variableGrid";
import Checkbox from "../input/Checkbox.vue";
import InfoLink from "./InfoLink.vue";

const props = defineProps<{
  legend: string;
  options: IFacetOption[];
}>();

const selected = defineModel<string[]>({ required: true });

function toggle(name: string) {
  selected.value = selected.value.includes(name)
    ? selected.value.filter((n) => n !== name)
    : [...selected.value, name];
}
</script>

<template>
  <fieldset>
    <legend
      class="font-sans text-body-base font-bold text-search-filter-group-title"
    >
      {{ legend }}
    </legend>
    <ul>
      <li
        v-for="option in props.options"
        :key="option.name"
        class="mt-2 flex items-center gap-2"
      >
        <label
          class="flex min-w-0 cursor-pointer items-center gap-2 text-body-sm text-search-filter-group-title"
        >
          <Checkbox
            :modelValue="selected.includes(option.name)"
            @update:modelValue="toggle(option.name)"
          />
          <span class="break-words">{{ option.label ?? option.name }}</span>
        </label>
        <InfoLink
          v-if="option.ontologyTermURI"
          :href="option.ontologyTermURI"
          :label="`More about ${option.label ?? option.name}`"
        />
      </li>
    </ul>
  </fieldset>
</template>
