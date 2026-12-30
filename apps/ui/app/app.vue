<script lang="ts" setup>
import { useHead } from "#app";
import { useSignedOutMessage } from "./composables/useSignedOutMessage";

useSignedOutMessage();

useHead({
  htmlAttrs: {
    lang: "en-GB",
  },
});
</script>

<template>
  <NuxtLayout>
    <NuxtPage />
  </NuxtLayout>
</template>
