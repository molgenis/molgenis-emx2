<script lang="ts" setup>
import { type IInputProps, type IValueLabel } from "../../types/types";
import type {
  CellValueType,
  columnValue,
} from "../../../metadata-utils/src/types";
import Input from "./Input.vue";
import Message from "./Message.vue";

const modelValue = defineModel<columnValue>({ required: true });

withDefaults(
  defineProps<
    IInputProps & {
      type: CellValueType;
      label?: string;
      description?: string | null;
      required?: boolean;
      errorMessage?: string | null;
      refSchemaId?: string;
      refTableId?: string;
      refLabel?: string;
      refColumns?: string[];
      refBackId?: string;
      rowKey?: any;
      options?: IValueLabel[];
      allowedValues?: string[];
      trueLabel?: string;
      falseLabel?: string;
      showClearButton?: boolean;
      align?: "horizontal" | "vertical";
    }
  >(),
  {
    // undefined (not Vue's implicit false) so Boolean.vue keeps its own default
    showClearButton: undefined,
  }
);
const emit = defineEmits(["focus", "blur"]);
</script>

<template>
  <div :id="id">
    <template v-if="label">
      <label :for="`${id}-input`">
        <span class="text-title-contrast font-bold">{{ label }}</span>
        <span class="text-required text-body-sm ml-3" v-if="required">
          Required
        </span>
      </label>
    </template>
    <div :id="`${id}-input-description`">
      <p v-if="description" class="text-input-description text-body-sm">
        {{ description }}
      </p>
    </div>
    <Input
      v-model="modelValue"
      :id="`${id}-input`"
      :type="type"
      :valid="valid"
      :invalid="invalid"
      :disabled="disabled"
      :describedBy="`${id}-input-description ${id}-input-error`"
      :placeholder="placeholder"
      :rowKey="rowKey"
      :options="options"
      :allowedValues="allowedValues"
      :required="required"
      :errorMessage="errorMessage"
      :refSchemaId="(refSchemaId as string)"
      :refTableId="(refTableId as string)"
      :refLabel="(refLabel as string)"
      :refColumns="refColumns"
      :refBackColumn="(refBackId as string)"
      :trueLabel="trueLabel"
      :falseLabel="falseLabel"
      :showClearButton="showClearButton"
      @blur="emit('blur')"
      @focus="emit('focus')"
      :align="align"
    />
    <div>
      <Message v-if="errorMessage" invalid :id="`${id}-input-error`">
        {{ errorMessage.replaceAll("\\'", "'") }}
      </Message>
    </div>
  </div>
</template>
