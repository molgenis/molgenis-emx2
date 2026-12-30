<script setup lang="ts">
import { computed, useId, type Component } from "vue";
import type { TabItem } from "../../types/types";
import Button from "./Button.vue";

/**
 * Tabs that all have a `to` are links to pages: they render as a `nav` and `active` follows
 * the route. Otherwise they are a `tablist` that switches the content of the default slot.
 */
const props = defineProps<{
  tabs: TabItem[];
  /** Names the tabs for screen readers. */
  label: string;
  /** Replaces the plain horizontal scrolling around the row of tabs. */
  scrollWrapper?: Component;
}>();

const active = defineModel<string>("active", { required: true });

const tabsId = useId();
const isNavigation = computed(() => props.tabs.every((tab) => tab.to));
const activeIndex = computed(() =>
  props.tabs.findIndex((tab) => tab.id === active.value)
);

const TAB_CLASSES = "mx-[1px] !h-16 !px-5 !text-body-base";

function getTargetIndex(key: string): number | undefined {
  const count = props.tabs.length;
  switch (key) {
    case "ArrowRight":
      return (activeIndex.value + 1) % count;
    case "ArrowLeft":
      return (activeIndex.value - 1 + count) % count;
    case "Home":
      return 0;
    case "End":
      return count - 1;
    default:
      return undefined;
  }
}

function handleKeydown(event: KeyboardEvent) {
  const isBrowserShortcut = event.altKey || event.ctrlKey || event.metaKey;
  const targetIndex = isBrowserShortcut ? undefined : getTargetIndex(event.key);
  if (targetIndex === undefined) return;

  const targetTab = props.tabs[targetIndex];
  if (!targetTab) return;
  event.preventDefault();
  active.value = targetTab.id;
  document.getElementById(tabElementId(targetIndex))?.focus();
}

function tabElementId(index: number) {
  return `${tabsId}-tab-${index}`;
}
</script>

<template>
  <component
    :is="scrollWrapper ?? 'div'"
    :class="{ 'mb-3 overflow-x-auto': !scrollWrapper }"
  >
    <nav v-if="isNavigation" class="flex w-max" :aria-label="label">
      <NuxtLink
        v-for="tab in tabs"
        :key="tab.id"
        :to="tab.to"
        custom
        v-slot="{ href, navigate }"
      >
        <Button
          type="tab"
          :class="TAB_CLASSES"
          :href="href ?? undefined"
          :aria-current="tab.id === active ? 'page' : undefined"
          @click="navigate"
        >
          {{ tab.label }}
        </Button>
      </NuxtLink>
    </nav>
    <div
      v-else
      class="flex w-max"
      role="tablist"
      :aria-label="label"
      @keydown="handleKeydown"
    >
      <Button
        v-for="(tab, index) in tabs"
        :id="tabElementId(index)"
        :key="tab.id"
        type="tab"
        role="tab"
        :class="TAB_CLASSES"
        :aria-controls="`${tabsId}-panel`"
        :aria-selected="tab.id === active"
        :tabindex="tab.id === active ? 0 : -1"
        @click="active = tab.id"
      >
        {{ tab.label }}
      </Button>
    </div>
  </component>

  <slot v-if="isNavigation" />
  <div
    v-else
    :id="`${tabsId}-panel`"
    role="tabpanel"
    :aria-labelledby="tabElementId(activeIndex)"
  >
    <slot />
  </div>
</template>
