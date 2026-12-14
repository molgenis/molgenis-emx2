<script lang="ts" setup>
import { ref, computed, watch } from "vue";
import { type IInputProps } from "../../../../types/types";
import type { recordValue } from "../../../../../metadata-utils/src/types";
import InputLabel from "../Label.vue";
import InputCheckboxIcon from "../../input/CheckboxIcon.vue";
import InputRadioIcon from "../../input/RadioIcon.vue";
import BaseIcon from "../../BaseIcon.vue";

const props = withDefaults(
  defineProps<
    IInputProps & {
      groupId: string;
      label: string;
      option: recordValue;
      checked?: boolean;
      multiselect?: boolean;
      collapseHiddenContent?: boolean | null;
    }
  >(),
  {
    placeholder: "Select an option",
    multiselect: false,
    collapseHiddenContent: true,
  }
);

const isExpanded = ref<boolean>(false);

const optionElemId = computed<string>(() => {
  return props.id.replace(/\\s+/g, "").toLowerCase();
});

const emit = defineEmits(["select", "deselect"]);

function toggleSelect(event: Event) {
  const target = event.target as HTMLInputElement;
  if (target.checked) {
    emit("select", props.label);
  } else {
    emit("deselect", props.label);
  }
}

watch(
  () => props.collapseHiddenContent,
  () => {
    if (!props.collapseHiddenContent) {
      isExpanded.value = false;
    } else {
      isExpanded.value = true;
    }
  }
);
</script>

<template>
  <div class="p-5 max-h-54 overflow-y-scroll bg-input">
    <div class="grid grid-cols-[2fr_42.5px] justify-start items-center">
      <InputLabel
        :for="`${id}-ref-dropdown-option-${optionElemId}-input`"
        class="group flex justify-start items-center relative gap-4"
        :class="{
          'text-disabled cursor-not-allowed': disabled,
          'text-title-contrast cursor-pointer ': !disabled,
        }"
      >
        <input
          :id="`${id}-ref-dropdown-option-${optionElemId}-input`"
          :type="multiselect ? 'checkbox' : 'radio'"
          :name="`${groupId}-ref-dropdown`"
          :value="label"
          :disabled="disabled"
          :checked="checked"
          class="sr-only"
          @change="toggleSelect"
        />
        <div class="-mt-1">
          <InputCheckboxIcon v-if="multiselect" :checked="checked" />
          <InputRadioIcon v-else :checked="checked" />
        </div>
        <span class="block text-input font-bold max-w-[475px] flex-1 truncate">
          {{ label }}
        </span>
      </InputLabel>
      <button
        :id="`${id}-ref-dropdown-option-${optionElemId}-toggle`"
        :aria-controls="`${id}-ref-dropdown-option-${optionElemId}-content`"
        :aria-expanded="isExpanded"
        :aria-haspopup="true"
        @click="isExpanded = !isExpanded"
        class="text-input"
      >
        <span class="sr-only"> {{ label }} information </span>
        <BaseIcon
          :width="18"
          name="caret-down"
          class="m-auto transition-all duration-default origin-center"
          :class="{
            'rotate-180': isExpanded,
          }"
        />
      </button>
    </div>
    <div
      :id="`${id}-ref-dropdown-option-${optionElemId}-content`"
      :aria-labelledby="`${id}-ref-dropdown-option-${optionElemId}-toggle`"
      class="px-4 pt-4 pb-2"
      :class="{
        hidden: disabled || !isExpanded,
      }"
    >
      <div class="pl-[30px]">
        <slot v-if="isExpanded"></slot>
      </div>
    </div>
  </div>
</template>
