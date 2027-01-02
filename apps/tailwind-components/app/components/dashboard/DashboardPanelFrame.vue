<script setup lang="ts">
import { computed, useId, useTemplateRef } from "vue";
import Button from "../Button.vue";
import Message from "../Message.vue";
import DashboardWatermark from "./DashboardWatermark.vue";

const props = withDefaults(
  defineProps<{
    title: string;
    level?: 2 | 3 | 4 | 5 | 6;
    busy?: boolean;
    waiting?: boolean;
    error?: string | null;
    retryable?: boolean;
    footer?: boolean;
  }>(),
  { level: 3, retryable: true }
);

const emit = defineEmits<{ retry: [] }>();
const id = useId();
const heading = computed(() => `h${props.level}`);
const body = useTemplateRef<HTMLElement>("body");
defineExpose({ body });
</script>

<template>
  <section
    class="flex flex-col h-full border border-theme rounded-alt p-3 bg-content text-record-value"
    :aria-labelledby="`${id}-title`"
    :aria-busy="busy || waiting"
  >
    <header class="flex flex-wrap items-center gap-x-4 gap-y-1 mb-2 shrink-0">
      <component
        :is="heading"
        :id="`${id}-title`"
        class="text-record-heading font-bold min-w-32 flex-1 break-words"
        >{{ title }}</component
      >
      <slot name="actions" />
    </header>

    <div
      ref="body"
      class="relative isolate min-h-0 flex-1 flex flex-col overflow-auto"
      role="region"
      tabindex="0"
      :aria-label="`${title}, content`"
    >
      <div v-if="error" role="alert">
        <Message :id="`${id}-error`" invalid>{{ error }}</Message>
        <Button
          v-if="retryable"
          type="text"
          size="small"
          label="Try again"
          @click="emit('retry')"
        />
      </div>
      <p v-else-if="waiting" role="status">Loading</p>
      <slot v-else />
    </div>

    <footer
      v-if="footer"
      class="relative isolate flex flex-wrap items-baseline gap-x-4 gap-y-1 mt-2 min-h-10 pr-28 shrink-0"
    >
      <DashboardWatermark />
      <slot name="footer" />
      <div class="basis-full empty:hidden"><slot name="note" /></div>
    </footer>
  </section>
</template>
