<script setup lang="ts">
import { useRuntimeConfig, useHead, useRouter, useState } from "nuxt/app";
import { useTheme } from "./composables/useTheme";
import Logo from "../../tailwind-components/app/components/Logo.vue";
import BackgroundGradient from "../../tailwind-components/app/components/BackgroundGradient.vue";
import { withCdnURL } from "../../tailwind-components/app/utils/withCdnURL";
import Button from "../../tailwind-components/app/components/Button.vue";
import { SIGN_IN_REQUIRED_STATE } from "./utils/signIn";

defineProps(["error"]);

const config = useRuntimeConfig();
const router = useRouter();
const isSignInRequired = useState<boolean>(SIGN_IN_REQUIRED_STATE);
const theme = isSignInRequired.value
  ? config.public.emx2Theme || "molgenis"
  : await useTheme();

const faviconHref = withCdnURL(
  config.public.emx2Theme
    ? `/_nuxt-styles/img/${config.public.emx2Theme}.ico`
    : "/_nuxt-styles/img/molgenis.ico",
  config.app.cdnURL
);

useHead({
  htmlAttrs: { "data-theme": theme },
  link: [{ rel: "icon", href: faviconHref }],
  titleTemplate: (titleChunk) => {
    return titleChunk
      ? `${titleChunk} | ${config.public.siteTitle}`
      : `${config.public.siteTitle}`;
  },
});
</script>

<template>
  <div
    class="overflow-x-clip min-h-screen bg-base-gradient relative after:bg-app-wrapper after:w-full after:h-[166px] after:top-0 after:absolute after:opacity-20 after:z-20 xl:after:hidden"
  >
    <div
      class="absolute top-0 left-0 z-10 w-screen h-screen overflow-hidden opacity-background-gradient"
    >
      <BackgroundGradient class="z-10" />
    </div>
    <div class="z-30 relative">
      <main>
        <slot>
          <div class="flex h-screen">
            <div class="m-auto">
              <div class="items-center justify-between hidden xl:flex h-25">
                <Logo />
              </div>
              <div class="font-display text-heading-7xl">
                Oops!, something went wrong.
              </div>
              <div class="py-5 text-heading-7xl">
                Status code: {{ error.statusCode }}
              </div>

              <div v-if="error.message" class="py-5 text-xl">
                <p>{{ error.message }}</p>
                <p v-if="config.public.debug">
                  Details (debug): {{ JSON.stringify(error, null, 2) }}
                </p>
              </div>
              <div class="py-5">
                <Button @click="router.go(-1)" label="Go back" size="medium" />
              </div>
            </div>
          </div>
        </slot>
      </main>
    </div>
  </div>
</template>
