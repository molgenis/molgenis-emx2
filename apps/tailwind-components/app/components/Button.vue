<script setup lang="ts">
//todo: refactor each button shape/flavor in separate easy to understand components so we get rid of weird mappings.
//similar to polymorphism in the inputs.

import { useElementSize } from "@vueuse/core";
import { computed, useTemplateRef, watchEffect } from "vue";
import type {
  ButtonIconPosition,
  ButtonSize,
  ButtonType,
} from "../../types/types.ts";
import BaseIcon from "./BaseIcon.vue";

const props = withDefaults(
  defineProps<{
    type?: ButtonType;
    size?: ButtonSize;
    label?: string;
    icon?: string;
    iconPosition?: ButtonIconPosition;
    disabled?: boolean;
    iconOnly?: boolean;
    /**
     * Icon-only (with tooltip) unless the nearest `@container` ancestor is at
     * least `@6xl` (72rem) wide; then the label is shown. Requires `label`.
     */
    responsiveLabel?: boolean;
    tooltip?: string;
    href?: string;
  }>(),
  {
    type: "primary",
    size: "medium",
    label: "",
    iconPosition: "left",
    disabled: false,
    iconOnly: false,
    responsiveLabel: false,
  }
);

watchEffect(() => {
  if (
    (props.iconOnly || props.responsiveLabel) &&
    (props.label === "" || props.label === undefined)
  ) {
    console.error("Icon only buttons must have a label");
  }
});

const COLOR_MAPPING: Record<ButtonType, string> = {
  primary:
    "tracking-widest uppercase rounded-alt font-display bg-button-primary text-button-primary border-button-primary hover:bg-button-primary-hover hover:text-button-primary-hover hover:border-button-primary-hover",
  secondary:
    "tracking-widest uppercase rounded-alt font-display bg-button-secondary text-button-secondary border-button-secondary hover:bg-button-secondary-hover hover:text-button-secondary-hover hover:border-button-secondary-hover",
  tertiary:
    "tracking-widest uppercase rounded-alt font-display bg-button-tertiary text-button-tertiary border-button-tertiary hover:bg-button-tertiary-hover hover:text-button-tertiary-hover hover:border-button-tertiary-hover",
  text: "group px-2 flex items-center text-button-text hover:bg-hover cursor-pointer disabled:cursor-not-allowed disabled:text-button-text-disabled disabled:hover:bg-transparent border-none h-auto",
  outline:
    "tracking-widest uppercase rounded-alt font-display bg-button-outline text-button-outline border-button-outline hover:bg-button-outline-hover hover:text-button-outline-hover hover:border-button-outline-hover",
  filterWell:
    "whitespace-nowrap bg-button-filter rounded-alt text-button-filter border-button-filter hover:bg-button-filter-hover hover:border-button-filter-hover focus:bg-button-filter-hover focus:border-button-filter-hover",
  tab: "bg-tab text-tab border-none whitespace-nowrap hover:bg-tab-hover hover:text-white aria-selected:bg-tab-active aria-selected:text-white aria-[current=page]:bg-tab-active aria-[current=page]:text-white focus-visible:outline focus-visible:outline-2 focus-visible:-outline-offset-4 focus-visible:outline-current",
  inline:
    "tracking-widest bg-none text-button-inline border-none hover:text-button-inline-hover rounded-full hover:bg-button-inline-hover disabled:text-button-inline-disabled disabled:border-0 disabled:hover:bg-transparent disabled:hover:text-button-inline-disabled",
};

const TEXT_STYLING = "text-button-text";

const SIZE_MAPPING = {
  tiny: "h-button-tiny p-2 text-heading-sm gap-2",
  small: "h-button-small px-5 text-heading-lg gap-3",
  medium: "h-button-default px-7.5 text-heading-xl gap-4",
  large: "h-button-large px-8.75 text-heading-xl gap-5",
};

const ICON_ONLY_SIZE_MAPPING = {
  tiny: "p-[7px] h-button-tiny w-button-tiny",
  small: "p-[11px] h-button-small w-button-small",
  medium: "p-[12px] h-button-default w-button-default",
  large: "p-[9px] h-button-large w-button-large",
};

// icon-only sizing by default, regular sizing from the @6xl container width up
const RESPONSIVE_LABEL_SIZE_MAPPING = {
  tiny: "h-button-tiny w-button-tiny p-[7px] @6xl:w-auto @6xl:p-2 @6xl:gap-2 @6xl:text-heading-sm",
  small:
    "h-button-small w-button-small p-[11px] @6xl:w-auto @6xl:px-5 @6xl:py-0 @6xl:gap-3 @6xl:text-heading-lg",
  medium:
    "h-button-default w-button-default p-[12px] @6xl:w-auto @6xl:px-7.5 @6xl:py-0 @6xl:gap-4 @6xl:text-heading-xl",
  large:
    "h-button-large w-button-large p-[9px] @6xl:w-auto @6xl:px-8.75 @6xl:py-0 @6xl:gap-5 @6xl:text-heading-xl",
};

const ICON_SIZE_MAPPING = {
  tiny: 16,
  small: 18,
  medium: 24,
  large: 36,
};

const ICON_POSITION_MAPPING = {
  left: "",
  right: "flex-row-reverse",
};

const sizeClasses = computed(() => {
  if (props.iconOnly) return ICON_ONLY_SIZE_MAPPING[props.size];
  if (props.responsiveLabel) return RESPONSIVE_LABEL_SIZE_MAPPING[props.size];
  return SIZE_MAPPING[props.size];
});

const iconPositionClass = computed(() => {
  return ICON_POSITION_MAPPING[props.iconPosition];
});

const iconSize = computed(() => {
  return ICON_SIZE_MAPPING[props.size];
});

// sr-only shrinks the hidden label to 1px; only observed for responsiveLabel
const labelElement = useTemplateRef<HTMLElement>("labelSpan");
const { width: labelWidth } = useElementSize(
  computed(() => (props.responsiveLabel ? labelElement.value : null))
);
const isLabelHidden = computed(() =>
  props.responsiveLabel ? labelWidth.value <= 1 : props.iconOnly
);

const tooltipText = computed(() => {
  return props.tooltip || isLabelHidden.value ? props.label : "";
});

const tag = computed(() => (props.href ? "a" : "button"));

// text and inline define their own disabled colors in COLOR_MAPPING;
// the disabled: variant is needed to win over the base and hover: color classes
const disabledClasses = computed(() => {
  if (!props.disabled) return "";
  return props.type === "text" || props.type === "inline"
    ? "cursor-not-allowed"
    : "cursor-not-allowed disabled:bg-button-disabled disabled:text-button-disabled disabled:border-button-disabled";
});
</script>

<template>
  <component
    :is="tag"
    :href="props.href"
    :disabled="disabled || undefined"
    v-tooltip.bottom="tooltipText"
    class="flex items-center justify-center border group-[.button-bar]:rounded-none group-[.button-bar]:first:rounded-l-alt group-[.button-bar]:last:rounded-r-alt duration-default ease-in-out"
    :class="[
      COLOR_MAPPING[props.type],
      sizeClasses,
      iconPositionClass,
      'transition-colors',
      disabledClasses,
    ]"
  >
    <BaseIcon v-if="icon" :name="icon" :width="iconSize" />
    <span
      ref="labelSpan"
      :class="`${type === 'text' && !disabled ? TEXT_STYLING : ''} ${
        iconOnly ? 'sr-only' : ''
      } ${responsiveLabel ? 'sr-only @6xl:not-sr-only whitespace-nowrap' : ''}`"
    >
      {{ label }}
      <slot />
    </span>
  </component>
</template>
