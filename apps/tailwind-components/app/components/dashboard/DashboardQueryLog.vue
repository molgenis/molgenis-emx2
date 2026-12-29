<script setup lang="ts">
import { ref, watch } from "vue";
import Button from "../Button.vue";

interface IDashboardQueryLog {
  id: string;
  log: { query: string; response: string }[];
}

const props = defineProps<IDashboardQueryLog>();

const open = ref(false);
const copyState = ref<"idle" | "copied" | "failed">("idle");

watch(
  () => props.log,
  () => {
    copyState.value = "idle";
  }
);

async function copyQueries() {
  const text = props.log
    .map((entry) => `${entry.query}\n${entry.response}`)
    .join("\n\n");
  try {
    await navigator.clipboard.writeText(text);
    copyState.value = "copied";
  } catch (reason) {
    console.error("Could not copy the queries", reason);
    copyState.value = "failed";
  }
}
</script>

<template>
  <div class="mt-4">
    <Button
      type="text"
      size="small"
      :label="open ? 'Hide query' : 'Show query'"
      :aria-expanded="open"
      :aria-controls="`${id}-queries`"
      @click="open = !open"
    />
    <div v-show="open" :id="`${id}-queries`">
      <Button type="text" size="small" label="Copy" @click="copyQueries" />
      <span role="status" class="text-body-sm">
        {{
          copyState === "copied"
            ? "Copied"
            : copyState === "failed"
            ? "Could not copy. Select the text and copy it by hand."
            : ""
        }}
      </span>
      <template v-for="(entry, i) in log" :key="i">
        <pre
          data-query
          class="whitespace-pre-wrap break-all text-body-sm p-2 bg-code-output text-code-output font-mono"
          >{{ entry.query }}</pre
        >
        <pre
          data-response
          class="whitespace-pre-wrap break-all text-body-sm mb-2 p-2 bg-code-output text-code-output font-mono"
          >{{ entry.response }}</pre
        >
      </template>
    </div>
  </div>
</template>
