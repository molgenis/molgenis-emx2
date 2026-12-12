<script setup lang="ts">
import { computed } from "vue";
import Button from "../Button.vue";

const props = defineProps<{ count: number }>();

const shownCount = computed(() => (props.count > 99 ? "99+" : props.count));
</script>

<template>
  <Button
    type="secondary"
    size="small"
    icon="shopping-cart"
    label="Cart"
    aria-haspopup="dialog"
  >
    <span class="inline-block h-6 w-6 rounded-full bg-button-cart-count">
      <span
        class="flex h-full w-full items-center justify-center pl-0.5 leading-none text-body-xs text-button-cart-count"
      >
        {{ shownCount }}
      </span>
    </span>
  </Button>
</template>
