<script setup lang="ts">
export interface IGridStatus {
  foundText: string;
  totalText: string;
  loading: boolean;
  hidden: number;
  showingAll: boolean;
  selectedOnly: boolean;
  search: string;
  threshold?: number;
}

defineProps<{ status: IGridStatus }>();
defineEmits<{ toggleHidden: []; showAll: []; clearSearch: [] }>();
const LINK = "text-link underline hover:text-link-hover";
</script>

<template>
  <p
    class="flex flex-wrap items-baseline gap-x-3 text-body-sm text-title-contrast"
    role="status"
  >
    <span>{{ status.foundText }}</span>
    <span>{{ status.totalText }}</span>
    <span v-if="status.loading">Updating counts</span>
    <span v-if="status.search">
      Search "{{ status.search }}"
      <button type="button" :class="LINK" @click="$emit('clearSearch')">
        (clear)
      </button>
    </span>
    <span v-if="status.selectedOnly">
      Selected only
      <button type="button" :class="LINK" @click="$emit('showAll')">
        (show all)
      </button>
    </span>
    <span v-if="status.hidden > 0">
      {{ status.hidden }} without data
      {{ status.showingAll ? "shown" : "hidden" }}
      <button type="button" :class="LINK" @click="$emit('toggleHidden')">
        ({{ status.showingAll ? "hide" : "show" }})
      </button>
    </span>
    <span v-if="status.threshold !== undefined" class="opacity-70">
      &lt;{{ status.threshold }} fewer than {{ status.threshold }} participants
      · 0 no data
    </span>
  </p>
</template>
