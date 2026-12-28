<script setup lang="ts">
import { computed, watch } from "vue";
import type { ICubePanel } from "../../../types/cube";
import {
  useCubeLoad,
  type CubeQuery,
  type ICubeLogEntry,
} from "../../composables/useCubeLoad";
import { readCount } from "../../utils/cube/count";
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
}

const props = defineProps<ICubeCountPanel>();

const emit = defineEmits<{
  log: [entries: ICubeLogEntry[]];
}>();

const { data, error, loading, log, run } = useCubeLoad<number>(
  () => props.query
);

watch(log, () => emit("log", log.value), { immediate: true });

const tileId = computed(() =>
  `cube-count-${props.panel.id}`.replace(/[^\w-]/g, "")
);

function load() {
  return run(async (ask) => {
    const responses = await ask({
      count: buildCountQuery(props.root, props.panel.path, props.filter),
    });
    return readCount(responses.count, props.root, props.panel.path);
  });
}

watch(
  () => JSON.stringify([props.filter, props.root, props.panel.path]),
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
        :to="href"
        class="flex flex-1 flex-col items-center justify-center gap-1 rounded-3px hover:bg-hover"
      >
        <span class="text-heading-7xl font-bold text-title-contrast">{{
          data
        }}</span>
        <span class="text-link underline"
          >Open {{ label }} in the table explorer</span
        >
      </NuxtLink>
      <p v-else role="status">Loading</p>
    </div>
  </section>
</template>
