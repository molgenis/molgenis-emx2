<script setup lang="ts">
import { computed, watch } from "vue";
import type { ICubePanel } from "../../../types/cube";
import {
  useCubeLoad,
  type CubeQuery,
  type ICubeLogEntry,
} from "../../composables/useCubeLoad";
import { readCount } from "../../utils/cube/count";
import type { ExplorerLink } from "../../utils/cube/explorer";
import type { CubeFilter } from "../../utils/cube/filter";
import { buildCountQuery } from "../../utils/cube/query";
import Button from "../Button.vue";
import Message from "../Message.vue";

type CountPanel = Extract<ICubePanel, { kind: "count" }>;

interface ICubeCountPanel {
  root: string;
  panel: CountPanel;
  filter?: CubeFilter;
  query: CubeQuery;
  label: string;
  href: string;
  explorer?: ExplorerLink;
}

const props = defineProps<ICubeCountPanel>();

const emit = defineEmits<{
  log: [entries: ICubeLogEntry[]];
}>();

const { data, error, loading, log, run } = useCubeLoad<{
  count: number;
  explorerHolds: boolean;
}>(() => props.query);

const onRoot = computed(() => props.panel.path.length === 0);

const selectionApplied = computed(
  () => props.explorer?.kind === "filtered" && data.value?.explorerHolds
);

const selectionDropped = computed(
  () =>
    onRoot.value &&
    props.explorer !== undefined &&
    props.explorer.kind !== "all" &&
    !selectionApplied.value
);

const target = computed(() =>
  props.explorer?.kind === "filtered" && selectionApplied.value
    ? `${props.href}?${new URLSearchParams(props.explorer.params)}`
    : props.href
);

const linkText = computed(() =>
  selectionDropped.value
    ? "Open all rows in the table explorer, the selection is not applied"
    : `Open ${props.label} in the table explorer`
);

watch(log, () => emit("log", log.value), { immediate: true });

const tileId = computed(() =>
  `cube-count-${props.panel.id}`.replace(/[^\w-]/g, "")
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
    return {
      count,
      explorerHolds:
        withChildren !== undefined &&
        readCount(responses.inclusive, root, panel.path) === count,
    };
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
    class="flex flex-col h-full border border-theme rounded-3px p-3 bg-content text-record-value"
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
        class="flex flex-1 flex-col items-center justify-center gap-1 rounded-3px hover:bg-hover"
      >
        <span class="text-heading-7xl font-bold text-title-contrast">{{
          data.count
        }}</span>
        <span class="text-link underline">{{ linkText }}</span>
      </NuxtLink>
      <p v-else role="status">Loading</p>
    </div>
  </section>
</template>
