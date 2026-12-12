<script setup lang="ts">
import { computed, ref } from "vue";
import type { IGridVariable } from "../../../types/variableGrid";
import {
  selectionSummary,
  summaryLine,
} from "../../utils/variableGrid/selectionSummary";

const props = withDefaults(
  defineProps<{
    selection: ReadonlySet<string>;
    variables: IGridVariable[];
    collectionEvents: string[];
    limit?: number;
  }>(),
  { limit: 8 }
);

const summary = computed(() =>
  selectionSummary(props.selection, props.variables, props.collectionEvents)
);
const lists = computed(() => [
  {
    id: "variables",
    title: "Variables",
    items: summary.value.variables.map((v) => ({ key: v.key, text: v.label })),
  },
  {
    id: "events",
    title: "Collection events",
    items: summary.value.events.map((e) => ({ key: e, text: e })),
  },
]);
const expanded = ref<ReadonlySet<string>>(new Set());
function toggle(id: string) {
  const next = new Set(expanded.value);
  if (!next.delete(id)) next.add(id);
  expanded.value = next;
}
</script>

<template>
  <div role="group" aria-label="Selection summary" class="text-title-contrast">
    <p class="font-bold" role="status" aria-live="polite">
      {{ summaryLine(summary) }}
    </p>
    <p v-if="summary.cells === 0" class="text-body-sm">Nothing selected yet.</p>
    <template v-else>
      <div v-for="list in lists" :key="list.id" class="mt-2">
        <h3 class="text-body-sm">{{ list.title }}</h3>
        <ul :data-list="list.id" class="flex flex-wrap gap-2">
          <li
            v-for="item in expanded.has(list.id)
              ? list.items
              : list.items.slice(0, limit)"
            :key="item.key"
            class="rounded-full border border-filter-divider px-3 py-1 text-body-sm"
          >
            {{ item.text }}
          </li>
          <li v-if="list.items.length > limit">
            <button
              type="button"
              class="rounded-full px-3 py-1 text-body-sm underline hover:bg-hover focus-visible:outline focus-visible:outline-2"
              :aria-expanded="expanded.has(list.id)"
              @click="toggle(list.id)"
            >
              {{
                expanded.has(list.id)
                  ? "Show fewer"
                  : `+${list.items.length - limit} more`
              }}
            </button>
          </li>
        </ul>
      </div>
    </template>
  </div>
</template>
