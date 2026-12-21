<script setup lang="ts">
import { computed } from "vue";
import {
  filledValues,
  type ILocalizedValue,
} from "../../util/schemaEditorUtils";

const props = defineProps<{ values?: ILocalizedValue[] }>();

const shown = computed(() => filledValues(props.values));
</script>

<template>
  <ul v-if="shown.length" class="list-none">
    <li v-for="entry in shown" :key="entry.locale">
      <span v-if="shown.length > 1" class="font-bold"
        >{{ entry.locale }}:
      </span>
      {{ entry.value }}
    </li>
  </ul>
</template>
