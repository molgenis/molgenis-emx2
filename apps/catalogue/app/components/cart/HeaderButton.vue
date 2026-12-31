<template>
  <Button
    label="Request"
    size="small"
    icon="shopping-cart"
    @click="$emit('click')"
  >
    <CountBadge :count="cartStore.cart.size" label="items in the request" />
  </Button>
</template>

<script lang="ts" setup>
import Button from "../../../../tailwind-components/app/components/Button.vue";
import CountBadge from "../../../../tailwind-components/app/components/label/CountBadge.vue";
import { useCartStore } from "../../stores/useCartStore";

const cartStore = useCartStore();

defineEmits<{ (e: "click"): void }>();
</script>
