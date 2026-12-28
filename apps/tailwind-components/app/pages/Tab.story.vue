<script setup lang="ts">
import { ref } from "vue";
import ScrollAreaHorizontal from "../components/ScrollAreaHorizontal.vue";
import Tab from "../components/Tab.vue";

const tabs = [
  { label: "Overview", content: "A short summary of the collection." },
  { label: "Variables", content: "The variables collected per participant." },
  { label: "Publications", content: "Papers that use this collection." },
];

const activeTabIndex = ref<number>(0);
const activeOverflowIndex = ref<number>(0);
</script>

<template>
  <div class="flex flex-col gap-8">
    <section>
      <h3 class="text-lg text-title mb-2">Active and inactive</h3>
      <div class="flex" role="tablist" aria-label="Tab states">
        <Tab active>Active tab</Tab>
        <Tab>Inactive tab</Tab>
      </div>
    </section>

    <section>
      <h3 class="text-lg text-title mb-2">Tabs that switch content</h3>
      <div class="flex" role="tablist" aria-label="Collection details">
        <Tab
          v-for="(tab, index) in tabs"
          :id="`tab-story-tab-${index}`"
          :key="tab.label"
          aria-controls="tab-story-panel"
          :active="index === activeTabIndex"
          @click="activeTabIndex = index"
        >
          {{ tab.label }}
        </Tab>
      </div>
      <div
        id="tab-story-panel"
        class="p-5 text-title-contrast"
        role="tabpanel"
        :aria-labelledby="`tab-story-tab-${activeTabIndex}`"
      >
        {{ tabs[activeTabIndex]?.content }}
      </div>
    </section>

    <section>
      <h3 class="text-lg text-title mb-2">
        More tabs than fit, in a scroll area
      </h3>
      <ScrollAreaHorizontal>
        <div class="flex w-max" role="tablist" aria-label="Sources">
          <Tab
            v-for="(_, index) in 20"
            :key="index"
            :active="index === activeOverflowIndex"
            @click="activeOverflowIndex = index"
          >
            Source {{ index + 1 }}
          </Tab>
        </div>
      </ScrollAreaHorizontal>
    </section>
  </div>
</template>
