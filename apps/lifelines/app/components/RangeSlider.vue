<script setup lang="ts">
import { computed, ref, watch } from "vue";

const props = defineProps<{
  id: string;
  min: number;
  max: number;
  minLabel: string;
  maxLabel: string;
}>();

const range = defineModel<[number, number]>({ required: true });

const from = ref(range.value[0]);
const to = ref(range.value[1]);

watch(range, ([newFrom, newTo]) => {
  from.value = newFrom;
  to.value = newTo;
});

const toPercentage = (value: number) =>
  ((value - props.min) / (props.max - props.min)) * 100;
const selectedStyle = computed(() => ({
  left: `${toPercentage(from.value)}%`,
  right: `${100 - toPercentage(to.value)}%`,
}));
const isFromOnTop = computed(() => toPercentage(from.value) > 50);

function moveFrom(event: Event) {
  const input = event.target as HTMLInputElement;
  from.value = Math.min(input.valueAsNumber, to.value);
  input.valueAsNumber = from.value;
}

function moveTo(event: Event) {
  const input = event.target as HTMLInputElement;
  to.value = Math.max(input.valueAsNumber, from.value);
  input.valueAsNumber = to.value;
}

function commit() {
  range.value = [from.value, to.value];
}
</script>

<template>
  <div>
    <output class="block mb-2.5" :for="`${id}-from ${id}-to`">
      {{ from }} – {{ to }}
    </output>
    <div class="relative h-5">
      <div class="track absolute inset-x-0 top-2 h-1 rounded-full" />
      <div class="absolute inset-x-2.5 top-2 h-1">
        <div
          class="absolute inset-y-0 rounded-full bg-button-primary"
          :style="selectedStyle"
        />
      </div>
      <input
        :id="`${id}-from`"
        type="range"
        class="range-input"
        :class="{ 'z-10': isFromOnTop }"
        :aria-label="minLabel"
        :min="min"
        :max="max"
        :value="from"
        @input="moveFrom"
        @change="commit"
      />
      <input
        :id="`${id}-to`"
        type="range"
        class="range-input"
        :aria-label="maxLabel"
        :min="min"
        :max="max"
        :value="to"
        @input="moveTo"
        @change="commit"
      />
    </div>
  </div>
</template>

<style scoped>
.track {
  background: var(--border-color-input);
}

/* Two range inputs on top of each other, where only the handles react to the pointer */
.range-input {
  position: absolute;
  inset: 0;
  width: 100%;
  margin: 0;
  appearance: none;
  background: transparent;
  pointer-events: none;
}

.range-input:focus {
  outline: none;
}

.range-input::-webkit-slider-thumb {
  width: 1.25rem;
  height: 1.25rem;
  appearance: none;
  border: 0;
  border-radius: 50%;
  background: var(--background-color-button-primary);
  cursor: pointer;
  pointer-events: auto;
}

.range-input::-moz-range-thumb {
  width: 1.25rem;
  height: 1.25rem;
  border: 0;
  border-radius: 50%;
  background: var(--background-color-button-primary);
  cursor: pointer;
  pointer-events: auto;
}

.range-input:focus-visible::-webkit-slider-thumb {
  outline: 2px solid var(--border-color-input-focused);
  outline-offset: 2px;
}

.range-input:focus-visible::-moz-range-thumb {
  outline: 2px solid var(--border-color-input-focused);
  outline-offset: 2px;
}
</style>
