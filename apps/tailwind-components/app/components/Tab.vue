<script setup lang="ts">
import Button from "./Button.vue";

/**
 * Place tabs inside an element with `role="tablist"` and keep one of them active:
 * only the active tab is in the tab order, the arrow keys reach the others.
 */
defineProps<{
  active?: boolean;
}>();

function getTargetIndex(key: string, current: number, count: number) {
  switch (key) {
    case "ArrowRight":
      return (current + 1) % count;
    case "ArrowLeft":
      return (current - 1 + count) % count;
    case "Home":
      return 0;
    case "End":
      return count - 1;
    default:
      return undefined;
  }
}

function handleKeydown(event: KeyboardEvent) {
  const currentTab = event.currentTarget as HTMLElement;
  const tabs = Array.from(
    currentTab
      .closest('[role="tablist"]')
      ?.querySelectorAll<HTMLElement>('[role="tab"]') ?? []
  );
  const targetIndex = getTargetIndex(
    event.key,
    tabs.indexOf(currentTab),
    tabs.length
  );
  if (targetIndex === undefined) return;

  const targetTab = tabs[targetIndex];
  if (!targetTab) return;
  event.preventDefault();
  targetTab.focus();
  targetTab.click();
}
</script>

<template>
  <Button
    type="tab"
    role="tab"
    class="mx-[1px] !h-16 !px-5 !text-body-base"
    :aria-selected="active"
    :tabindex="active ? 0 : -1"
    @keydown="handleKeydown"
  >
    <slot></slot>
  </Button>
</template>
