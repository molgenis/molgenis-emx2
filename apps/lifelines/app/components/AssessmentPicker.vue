<script setup lang="ts">
import { computed } from "vue";
import Button from "../../../tailwind-components/app/components/Button.vue";
import type { IAssessment } from "../../interfaces/generated/lifelines";

const props = defineProps<{
  assessments: Pick<IAssessment, "id" | "name">[];
}>();

const hiddenIds = defineModel<number[]>("hiddenIds", { required: true });

const shownCount = computed(
  () => props.assessments.filter(({ id }) => isShown(id)).length
);

function isShown(id: number) {
  return !hiddenIds.value.includes(id);
}

function toggle(id: number) {
  hiddenIds.value = isShown(id)
    ? [...hiddenIds.value, id]
    : hiddenIds.value.filter((hiddenId) => hiddenId !== id);
}

function hideAll() {
  hiddenIds.value = props.assessments.map(({ id }) => id);
}
</script>

<template>
  <div role="group" aria-labelledby="assessments-title">
    <div class="flex flex-wrap items-center gap-2.5 mb-2.5">
      <h3 id="assessments-title" class="font-bold">Assessments</h3>
      <span role="status">
        {{ shownCount }} of {{ assessments.length }} shown
      </span>
      <Button
        type="text"
        size="tiny"
        label="Show all"
        :disabled="shownCount === assessments.length"
        @click="hiddenIds = []"
      />
      <Button
        type="text"
        size="tiny"
        label="Hide all"
        :disabled="shownCount === 0"
        @click="hideAll"
      />
    </div>
    <ul class="flex flex-wrap gap-2">
      <li v-for="{ id, name } in assessments" :key="id">
        <Button
          type="filterWell"
          size="tiny"
          :class="{ '!bg-button-primary !text-button-primary': isShown(id) }"
          :label="name"
          :aria-pressed="isShown(id)"
          @click="toggle(id)"
        />
      </li>
    </ul>
  </div>
</template>
