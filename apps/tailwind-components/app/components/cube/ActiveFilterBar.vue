<script setup lang="ts">
import Button from "../Button.vue";

interface IActiveFilterBar {
  groups: {
    id: string;
    label: string;
    filters: { key: string; label: string }[];
  }[];
}

defineProps<IActiveFilterBar>();

const emit = defineEmits<{
  remove: [key: string];
  clearAll: [];
}>();
</script>

<template>
  <section
    v-if="groups.length"
    aria-label="Active filters"
    class="flex flex-col gap-2 bg-sidebar-gradient rounded-alt px-3 py-2"
  >
    <div
      v-for="group in groups"
      :key="group.id"
      class="flex flex-wrap items-center gap-3"
    >
      <h3 class="text-search-filter-group-title text-body-sm font-bold">
        {{ group.label }}
      </h3>
      <ul class="list-none m-0 p-0 flex flex-wrap gap-2">
        <li v-for="filter in group.filters" :key="filter.key">
          <Button
            type="filterWell"
            size="tiny"
            icon="cross"
            iconPosition="right"
            :label="filter.label"
            @click="emit('remove', filter.key)"
          >
            <span class="sr-only">, remove filter</span>
          </Button>
        </li>
      </ul>
    </div>
    <div>
      <Button type="text" size="tiny" @click="emit('clearAll')">
        Clear all
      </Button>
    </div>
  </section>
</template>
