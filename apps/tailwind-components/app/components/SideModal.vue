<script setup lang="ts">
import { useEventListener } from "@vueuse/core";
import { computed, ref, useId, useTemplateRef, watch } from "vue";
import type { INotificationType } from "../../types/types";
import BaseIcon from "./BaseIcon.vue";

const ariaId = useId();
const props = withDefaults(
  defineProps<{
    slideInRight?: boolean;
    fullScreen?: boolean;
    show?: boolean;
    buttonAlignment?: "left" | "center" | "right";
    includeFooter?: boolean;
    type?: INotificationType;
    modal?: boolean;
    fullHeight?: boolean;
  }>(),
  {
    show: false,
    slideInRight: false,
    fullScreen: true,
    buttonAlignment: "center",
    includeFooter: true,
    type: "info",
    modal: true,
    fullHeight: false,
  }
);

const isVisibile = ref(props.show);
const dropdown = useTemplateRef<{ hide: () => void }>("dropdown");

function showModal() {
  isVisibile.value = true;
}

function hideModal() {
  isVisibile.value = false;
}

const emit = defineEmits(["close"]);
defineExpose({ showModal, hideModal });

const preAnimation = () => {
  if (props.slideInRight) {
    document.body.classList.add("v-popper_right");
  }
};

const onShow = () => {
  if (props.modal) document.body.classList.add("no-scroll");
};

useEventListener(document, "keydown", (event: KeyboardEvent) => {
  if (!props.modal && event.key === "Escape") dropdown.value?.hide();
});

const onHide = () => {
  document.body.classList.remove("no-scroll");
  setTimeout(() => {
    document.body.classList.remove("v-popper_right");
    emit("close");
    isVisibile.value = false;
  }, 150);
};

watch(
  () => props.show,
  (value) => {
    isVisibile.value = value;
  }
);

const roundedClass = props.slideInRight
  ? "rounded-l-alt right-0"
  : "rounded-r-alt";

const fullScreenClass = computed(() =>
  props.fullScreen ? "w-[95vw]" : "lg:w-[33vw] md:w-[50vw] w-[95vw]"
);
const buttonAlignmentSet = {
  left: "justify-left",
  center: "justify-around",
  right: "justify-left",
};
const buttonAlignmentClass = buttonAlignmentSet[props.buttonAlignment];

const padded = computed(() => !["success", "error"].includes(props.type));

const bgClass = computed(() => {
  switch (props.type) {
    case "light":
      return "bg-white";
    case "dark":
      return "bg-black";
    case "success":
      return "bg-valid";
    case "error":
      return "bg-invalid";
    case "warning":
      return "bg-yellow-500";
    case "info":
      return "bg-blue-500";
  }
});
</script>

<template>
  <VDropdown
    ref="dropdown"
    :aria-id="ariaId"
    :shown="isVisibile"
    :autoHide="modal"
    :popperClass="modal ? undefined : 'side-modal-open'"
    :positioning-disabled="true"
    @show="preAnimation()"
    @apply-show="onShow()"
    @apply-hide="onHide()"
  >
    <slot name="button"></slot>
    <template #popper="{ hide }">
      <div
        :class="[
          `fixed top-8 calc-remaining-max-height overflow-hidden ${bgClass} ${roundedClass} ${fullScreenClass}`,
          { 'h-[calc(100vh-4rem)]': fullHeight },
          { 'shadow-no-background-modal': !modal },
        ]"
        :style="modal ? undefined : { pointerEvents: 'auto' }"
      >
        <div :class="{ 'flex h-full flex-col': fullHeight }">
          <div :class="{ 'min-h-0 flex-1': fullHeight }">
            <button
              @click="hide()"
              class="absolute top-7 right-7 z-10"
              :class="{
                'text-invalid': type === 'error',
                'text-valid': type === 'success',
              }"
            >
              <BaseIcon name="cross" />
            </button>

            <div
              class="calc-remaining-max-height"
              :class="{
                'h-full overflow-hidden': fullHeight,
                'overflow-auto': !fullHeight,
                'pb-12': padded && !fullHeight,
              }"
            >
              <slot :hide="hide"></slot>
            </div>
          </div>

          <div
            v-if="includeFooter"
            :class="fullHeight ? 'shrink-0' : 'absolute inset-x-0 bottom-0'"
          >
            <div
              :class="`flex items-center ${buttonAlignmentClass} px-6 bg-modal-footer h-modal-footer`"
            >
              <slot name="footer" :hide="hide"></slot>
            </div>
          </div>
        </div>
      </div>
    </template>
  </VDropdown>
</template>

<style>
.calc-remaining-max-height {
  max-height: calc(100vh - 4rem);
}

body.no-scroll {
  overflow: hidden;
}
</style>
