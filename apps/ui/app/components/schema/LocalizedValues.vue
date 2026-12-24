<script setup lang="ts">
import { computed } from "vue";
import ShowMore from "../../../../tailwind-components/app/components/ShowMore.vue";
import {
  filledValues,
  type ILocalizedValue,
} from "../../util/schemaEditorUtils";

const props = withDefaults(
  defineProps<{ values?: ILocalizedValue[]; maxLines?: number }>(),
  { maxLines: 2 }
);

const SHOW_ALL_LINES = 1000;

const shown = computed(() => filledValues(props.values));
</script>

<template>
  <ul v-if="shown.length" class="list-none">
    <li v-for="entry in shown" :key="entry.locale">
      <ShowMore :maxLines="maxLines" :lineStep="SHOW_ALL_LINES">
        <span v-if="shown.length > 1" class="font-bold"
          >{{ entry.locale }}:
        </span>
        {{ entry.value }}
        <template #more>
          <span aria-hidden="true" class="px-1 font-bold">…</span>
          <span class="sr-only">show more</span>
        </template>
      </ShowMore>
    </li>
  </ul>
</template>
