<script setup lang="ts">
import InputCheckboxGroup from "../../../tailwind-components/app/components/input/CheckboxGroup.vue";
import type { IValueLabel } from "../../../tailwind-components/types/types";
import {
  MAX_YEAR_OF_BIRTH,
  MIN_YEAR_OF_BIRTH,
  SUBCOHORTS,
  type ParticipantFilters,
} from "../utils/participantFilters";
import RangeSlider from "./RangeSlider.vue";

defineProps<{
  ageGroups: IValueLabel[];
  genders: IValueLabel[];
}>();

const filters = defineModel<ParticipantFilters>({ required: true });

const ageFilters = [
  { key: "ageAtBaseline", label: "Baseline" },
  { key: "ageAtSecondAssessment", label: "Second assessment" },
  { key: "ageAtThirdAssessment", label: "Third assessment" },
] as const;

function update<Key extends keyof ParticipantFilters>(
  key: Key,
  value: ParticipantFilters[Key]
) {
  filters.value = { ...filters.value, [key]: value };
}
</script>

<template>
  <form class="flex flex-col gap-5" @submit.prevent>
    <fieldset>
      <legend class="mb-2.5 font-bold">Age at</legend>
      <div class="flex flex-col gap-3">
        <fieldset v-for="{ key, label } in ageFilters" :key="key">
          <legend class="mb-1">{{ label }}</legend>
          <InputCheckboxGroup
            :id="key"
            :options="ageGroups"
            :modelValue="filters[key]"
            @update:modelValue="update(key, $event as string[])"
          />
        </fieldset>
      </div>
    </fieldset>
    <fieldset>
      <legend class="mb-2.5 font-bold">Year of birth</legend>
      <RangeSlider
        id="year-of-birth"
        :min="MIN_YEAR_OF_BIRTH"
        :max="MAX_YEAR_OF_BIRTH"
        minLabel="Year of birth from"
        maxLabel="Year of birth to"
        :modelValue="filters.yearOfBirth"
        @update:modelValue="update('yearOfBirth', $event)"
      />
    </fieldset>
    <fieldset>
      <legend class="mb-2.5 font-bold">Gender</legend>
      <InputCheckboxGroup
        id="gender"
        :options="genders"
        :modelValue="filters.gender"
        @update:modelValue="update('gender', $event as string[])"
      />
    </fieldset>
    <fieldset>
      <legend class="mb-2.5 font-bold">Subcohort</legend>
      <InputCheckboxGroup
        id="subcohort"
        :options="SUBCOHORTS"
        :modelValue="filters.subcohorts"
        @update:modelValue="update('subcohorts', $event as string[])"
      />
    </fieldset>
  </form>
</template>
