<script setup lang="ts">
import CountBadge from "../../components/label/CountBadge.vue";
import Button from "../../components/Button.vue";
</script>

<template>
  <h2>default</h2>
  <CountBadge :count="7" label="variables in the cart" />

  <h2>capped</h2>
  <CountBadge :count="250" label="variables in the cart" />

  <h2>inside a button</h2>
  <Button type="secondary" size="small" icon="shopping-cart" label="Cart">
    <CountBadge :count="12" label="variables" />
  </Button>
</template>
