<!-- eslint-disable vue/multi-word-component-names -->
<script setup lang="ts">
import { useRuntimeConfig } from "#app";
import { shallowRef } from "vue";
import { useRoute } from "vue-router";
import { toLogoPath } from "../utils/logoPath";

defineProps<{
  link?: string;
  image?: string;
  imageDark?: string;
  alt?: string;
}>();

const config = useRuntimeConfig();
const route = useRoute();
const logoFileName =
  (route.query.logo as string) || (config.public.emx2Logo as string);

// load the svg data from the public folder
const svg = shallowRef();
if (logoFileName) {
  svg.value = toLogoPath(logoFileName);
}
</script>
<template>
  <NuxtLink :to="link" class="block">
    <span class="sr-only">Go to home</span>
    <template v-if="image">
      <img
        :src="image"
        :alt="alt"
        class="w-50px h-auto"
        :class="{ 'logo-for-light-theme': imageDark }"
        style="background-color: white"
      />
      <img
        v-if="imageDark"
        :src="imageDark"
        :alt="alt"
        class="w-50px h-auto logo-for-dark-theme"
      />
    </template>
    <img
      v-else-if="svg"
      :src="svg"
      :alt="alt ?? 'logo'"
      class="object-contain max-h-12.5 max-w-96 py-1"
    />
    <img
      v-else
      class="w-50px h-auto"
      src="data:image/png;base64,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"
    />
  </NuxtLink>
</template>
