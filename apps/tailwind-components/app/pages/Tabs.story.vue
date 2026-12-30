<script setup lang="ts">
import { ref } from "vue";
import Tabs from "../components/Tabs.vue";
import type { TabItem } from "../../types/types";

const TABS: TabItem[] = [
  { id: "overview", label: "Overview" },
  { id: "variables", label: "Variables" },
  { id: "publications", label: "Publications" },
];

const CONTENT: Record<string, string> = {
  overview: "A short summary of the collection.",
  variables: "The variables collected per participant.",
  publications: "Papers that use this collection.",
};

const SOURCES: TabItem[] = Array.from({ length: 20 }, (_, index) => ({
  id: `source-${index + 1}`,
  label: `Source ${index + 1}`,
}));

const PAGES: TabItem[] = [
  { id: "tabs", label: "Tabs", to: "/Tabs.story" },
  { id: "button", label: "Button", to: "/Button.story" },
];

const activeTab = ref("overview");
const activeSource = ref("source-1");
</script>

<template>
  <div class="flex flex-col gap-8 text-title">
    <section>
      <h3 class="text-lg mb-2">Tabs that switch content</h3>
      <Tabs v-model:active="activeTab" :tabs="TABS" label="Collection details">
        <p class="p-5">{{ CONTENT[activeTab] }}</p>
      </Tabs>
    </section>

    <section>
      <h3 class="text-lg mb-2">Tabs with a `to` are links to pages</h3>
      <Tabs active="tabs" :tabs="PAGES" label="Example pages" />
    </section>

    <section>
      <h3 class="text-lg mb-2">More tabs than fit: the row scrolls</h3>
      <Tabs v-model:active="activeSource" :tabs="SOURCES" label="Sources">
        <p class="p-5">Content of {{ activeSource }}</p>
      </Tabs>
    </section>
  </div>
</template>
