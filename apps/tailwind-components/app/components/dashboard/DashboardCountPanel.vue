<script setup lang="ts">
import { computed, useId, watch } from "vue";
import type { IDashboardPanel } from "../../../types/dashboard";
import {
  useDashboardLoad,
  type GroupByQuery,
  type IGroupByLogEntry,
} from "../../composables/useDashboardLoad";
import { readCount } from "../../utils/dashboard/count";
import type { ExplorerLink } from "../../utils/dashboard/explorer";
import type { GroupByFilter } from "../../utils/dashboard/filter";
import { buildCountQuery } from "../../utils/dashboard/query";
import Button from "../Button.vue";
import Message from "../Message.vue";

type CountPanel = Extract<IDashboardPanel, { kind: "count" }>;

interface IDashboardCountPanel {
  root: string;
  panel: CountPanel;
  filter?: GroupByFilter;
  query: GroupByQuery;
  label: string;
  href: string;
  explorer?: ExplorerLink;
}

const uid = useId();
const props = defineProps<IDashboardCountPanel>();

const emit = defineEmits<{
  log: [entries: IGroupByLogEntry[]];
}>();

const { data, error, loading, log, run } = useDashboardLoad<{
  count: number;
  applied: Record<string, string> | null;
}>(() => props.query);

watch(log, () => emit("log", log.value), { immediate: true });

const selectionDropped = computed(
  () =>
    props.explorer !== undefined &&
    props.explorer.kind !== "all" &&
    data.value?.applied === null
);

const target = computed(() =>
  data.value?.applied
    ? `${props.href}?${new URLSearchParams(data.value.applied)}`
    : props.href
);

const linkText = computed(() =>
  selectionDropped.value
    ? "Open all rows in the explorer (selection not applied)"
    : `Open ${props.label} in the table explorer`
);

const tileId = computed(() =>
  `${uid}-dashboard-count-${props.panel.id}`.replace(/[^\w-]/g, "")
);

function load() {
  return run(async (ask) => {
    const { explorer, root, panel, filter } = props;
    const withChildren =
      explorer?.kind === "filtered" && panel.path.length === 0
        ? explorer.withChildren
        : undefined;
    const responses = await ask({
      count: buildCountQuery(root, panel.path, filter),
      ...(withChildren && {
        inclusive: buildCountQuery(root, panel.path, withChildren),
      }),
    });
    const count = readCount(responses.count, root, panel.path);
    const holds =
      explorer?.kind === "filtered" &&
      withChildren !== undefined &&
      readCount(responses.inclusive, root, panel.path) === count;
    return { count, applied: holds ? explorer.params : null };
  });
}

watch(
  () =>
    JSON.stringify([
      props.filter,
      props.root,
      props.panel.path,
      props.explorer,
    ]),
  load,
  {
    immediate: true,
  }
);
</script>

<template>
  <section
    class="flex flex-col h-full border border-theme rounded-alt p-3 bg-content text-record-value"
    :aria-label="label"
    :aria-busy="loading"
  >
    <header class="flex flex-wrap items-center gap-x-4 gap-y-1 mb-2 shrink-0">
      <h3 class="text-record-heading font-bold min-w-32 flex-1 break-words">
        {{ label }}
      </h3>
      <slot name="actions" />
    </header>

    <div class="min-h-0 flex-1 flex flex-col overflow-auto">
      <div v-if="error" role="alert">
        <Message :id="`${tileId}-error`" invalid>{{ error }}</Message>
        <Button type="text" size="small" label="Try again" @click="load()" />
      </div>
      <NuxtLink
        v-else-if="data !== null"
        :to="target"
        class="flex flex-1 flex-col items-center justify-center gap-1 rounded-alt hover:bg-hover"
      >
        <span class="text-heading-7xl font-bold text-title-contrast">{{
          data.count
        }}</span>
        <span class="text-link underline text-center text-body-sm">{{
          linkText
        }}</span>
      </NuxtLink>
      <p v-else role="status">Loading</p>
    </div>
  </section>
</template>
