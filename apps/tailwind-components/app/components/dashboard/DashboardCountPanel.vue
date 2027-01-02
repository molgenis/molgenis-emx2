<script setup lang="ts">
import { computed, watch } from "vue";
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
import DashboardPanelFrame from "./DashboardPanelFrame.vue";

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
  `dashboard-count-${props.panel.id}`.replace(/[^\w-]/g, "")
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
  <DashboardPanelFrame
    :title="label"
    :busy="loading"
    :waiting="data === null && !error"
    :error="error"
    @retry="load()"
  >
    <template #actions><slot name="actions" /></template>
    <NuxtLink
      v-if="data !== null"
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
  </DashboardPanelFrame>
</template>
