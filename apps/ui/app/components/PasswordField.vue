<script setup lang="ts">
import InputString from "../../../tailwind-components/app/components/input/String.vue";
import Message from "../../../tailwind-components/app/components/Message.vue";

const modelValue = defineModel<string>({ required: true });

defineProps<{
  id: string;
  label: string;
  autocomplete: string;
  required?: boolean;
  errorMessage?: string;
}>();
</script>

<template>
  <div :id="id">
    <label :for="`${id}-input`">
      <span class="text-title-contrast font-bold">{{ label }}</span>
      <span v-if="required" class="text-required text-body-sm ml-3">
        Required
      </span>
    </label>
    <InputString
      :id="`${id}-input`"
      v-model="modelValue"
      type="password"
      :autocomplete="autocomplete"
      :invalid="!!errorMessage"
      :describedBy="`${id}-input-error`"
    />
    <Message v-if="errorMessage" invalid :id="`${id}-input-error`">
      {{ errorMessage }}
    </Message>
  </div>
</template>
