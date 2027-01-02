<script setup lang="ts">
import { computed, useTemplateRef } from "vue";
import Button from "../Button.vue";
import Modal from "../Modal.vue";

defineProps<{
  id: string;
  title: string;
  keepLabel: string;
  confirmLabel: string;
  disabled?: boolean;
}>();

const emit = defineEmits<{ keep: []; confirm: [] }>();

const confirmButton = useTemplateRef<{ $el: HTMLElement }>("confirmButton");
defineExpose({ el: computed(() => confirmButton.value?.$el) });
</script>

<template>
  <Modal
    :id="id"
    :title="title"
    size="small"
    :visible="true"
    @update:visible="!$event && emit('keep')"
  >
    <p class="p-8 text-record-value"><slot /></p>
    <template #footer>
      <menu class="flex items-center justify-end gap-4 h-modal-footer">
        <Button type="secondary" :label="keepLabel" @click="emit('keep')" />
        <Button
          ref="confirmButton"
          type="primary"
          :label="confirmLabel"
          :disabled="disabled"
          @click="emit('confirm')"
        />
      </menu>
    </template>
  </Modal>
</template>
