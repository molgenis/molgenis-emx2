<script setup lang="ts">
import logo from "../../assets/img/molgenis-logo-blue-small.svg";

const WATERMARK_CLASS =
  "pointer-events-none select-none absolute bottom-2 right-2 -z-10 w-24 opacity-20 grayscale";
</script>

<template>
  <img
    data-watermark
    :src="logo"
    alt=""
    aria-hidden="true"
    :class="WATERMARK_CLASS"
  />
</template>
