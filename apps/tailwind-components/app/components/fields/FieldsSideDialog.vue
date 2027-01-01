<script setup lang="ts">
import SideModal from "../SideModal.vue";

withDefaults(
  defineProps<{
    title: string;
    show?: boolean;
  }>(),
  { show: false }
);

defineEmits<{ close: [] }>();
</script>

<template>
  <SideModal
    :show="show"
    :fullScreen="false"
    fullHeight
    :includeFooter="!!$slots.footer"
    type="light"
    @close="$emit('close')"
  >
    <template #button><slot name="button" /></template>
    <template #default="{ hide }">
      <section :aria-label="title" class="flex h-full flex-col gap-3 p-6">
        <h2 class="pr-10 font-display text-heading-xl text-record-heading">
          {{ title }}
        </h2>
        <slot name="top" />
        <div class="min-h-0 flex-1"><slot :hide="hide" /></div>
      </section>
    </template>
    <template v-if="$slots.footer" #footer>
      <div class="flex w-full items-center justify-end gap-2">
        <slot name="footer" />
      </div>
    </template>
  </SideModal>
</template>
