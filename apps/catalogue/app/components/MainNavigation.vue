<script setup lang="ts">
import { useId } from "vue";
import BaseIcon from "../../../tailwind-components/app/components/BaseIcon.vue";
import type { INavigationItem } from "../../interfaces/types";

const ariaId = useId();
interface PropType {
  maximumButtonShown?: number;
  invert?: boolean;
  navigation: INavigationItem[];
  showMoreButton?: boolean;
}

const props: PropType = withDefaults(defineProps<PropType>(), {
  maximumButtonShown: 4,
  showMoreButton: true,
  invert: false,
});

const mainButtons = props.navigation.slice(0, props.maximumButtonShown);
const subButtons = props.navigation.slice(props.maximumButtonShown);
const active = "underline";
</script>

<template>
  <nav class="flex items-center justify-between gap-6 xl:justify-center">
    <NuxtLink
      v-for="button in mainButtons"
      :to="button.link"
      :external="button.external"
      class="flex items-center gap-1 tracking-widest transition-colors border border-b-0 border-transparent font-display text-heading-xl hover:underline"
      :class="invert ? 'text-menu-dynamic' : 'text-menu'"
    >
      {{ button.label }}
    </NuxtLink>

    <VMenu
      :aria-id="ariaId"
      placement="bottom-end"
      :distance="-1"
      v-if="subButtons.length > 0 && showMoreButton"
    >
      <button
        class="flex items-center gap-1 pt-3 pb-2 pl-4 pr-2 -mt-3 -ml-4 tracking-widest transition-colors duration-300 translate-y-1 border border-b-0 border-transparent rounded-t-base font-display text-heading-xl hover:border-white"
        :class="invert ? 'text-menu-dynamic' : 'text-menu'"
      >
        More
        <BaseIcon name="caret-down" />
      </button>

      <template #popper>
        <ol
          class="flex flex-col gap-1.5 bg-white text-body-base rounded-base rounded-tr-none shadow-xl p-6"
        >
          <li v-for="button in subButtons">
            <NuxtLink
              :to="button.link"
              :external="button.external"
              class="font-bold transition-colors text-sub-menu hover:text-sub-menu-hover hover:underline"
            >
              {{ button.label }}
            </NuxtLink>
          </li>
        </ol>
      </template>
    </VMenu>
  </nav>
</template>

<style>
.v-popper--theme-menu .v-popper__arrow-container {
  display: none;
}

.v-popper--theme-menu .v-popper__inner {
  border-radius: 0;
  box-shadow: none;
  border: 0;
  background: none;
  padding: 0;
  overflow: unset;
}
</style>
