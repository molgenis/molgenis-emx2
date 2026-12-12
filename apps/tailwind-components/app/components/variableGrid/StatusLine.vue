<script setup lang="ts">
export interface IGridStatus {
  foundText: string;
  totalText: string;
  loading: boolean;
  hidden: number;
  showingAll: boolean;
}

defineProps<{ status: IGridStatus }>();
defineEmits<{ toggleHidden: [] }>();
</script>

<template>
  <p
    class="flex flex-wrap items-baseline gap-x-3 text-body-sm text-title-contrast"
    role="status"
  >
    <span>{{ status.foundText }}</span>
    <span>{{ status.totalText }}</span>
    <span v-if="status.loading">Updating counts</span>
    <span v-if="status.hidden > 0">
      {{ status.hidden }} without data
      {{ status.showingAll ? "shown" : "hidden" }}
      <button
        type="button"
        class="text-link underline hover:text-link-hover"
        @click="$emit('toggleHidden')"
      >
        ({{ status.showingAll ? "hide" : "show" }})
      </button>
    </span>
  </p>
</template>
