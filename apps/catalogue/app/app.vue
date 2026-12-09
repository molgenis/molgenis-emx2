<script setup lang="ts">
import { useRuntimeConfig, useCookie, useHead, useState } from "#app";
import { useGtag, useCartStore, useTheme } from "#imports";
import { computed, ref, type Ref } from "vue";
import BottomModal from "../app/components/BottomModal.vue";
import Button from "../../tailwind-components/app/components/Button.vue";
import BackgroundGradient from "../../tailwind-components/app/components/BackgroundGradient.vue";
import { withCdnURL } from "../../tailwind-components/app/utils/withCdnURL";
import SignInForm from "./components/SignInForm.vue";
import { SIGN_IN_REQUIRED_STATE } from "./utils/signIn";
import type { analyticsService } from "../interfaces/types";

const config = useRuntimeConfig();
const isSignInRequired = useState<boolean>(SIGN_IN_REQUIRED_STATE);
const theme = isSignInRequired.value
  ? config.public.emx2Theme || "molgenis"
  : await useTheme();
const { initialize } = useGtag();

if (!isSignInRequired.value) {
  useCartStore();
}

const GOOGLE_ANALYTICS: analyticsService = "google-analytics";
const SITE_IMPROVE: analyticsService = "site-improve";
const PIWIK_PRO: analyticsService = "piwik-pro";

const scriptMap: Record<analyticsService, string> = {
  [GOOGLE_ANALYTICS]: `https://www.googletagmanager.com/gtag/js?id=${config.public.analyticsKey}`,
  [SITE_IMPROVE]: `https://siteimproveanalytics.com/js/siteanalyze_${config.public.analyticsKey}.js`,
  [PIWIK_PRO]: `https://${config.public.analyticsDomain}/${config.public.analyticsKey}.js`,
};

const analyticsService: Ref<analyticsService | undefined> = computed(() => {
  const profiderFromConfig = config.public.analyticsProvider;
  if (Object.keys(scriptMap).includes(profiderFromConfig)) {
    return profiderFromConfig as analyticsService;
  } else {
    return undefined;
  }
});

const isAnalyticsAllowedCookie = useCookie("mg_allow_analytics", {
  maxAge: 34560000,
});

const showCookieWall = ref(
  !!(config.public.analyticsKey && isAnalyticsAllowedCookie.value === undefined)
);

function setAnalyticsCookie(value: boolean) {
  isAnalyticsAllowedCookie.value = value.toString();
  showCookieWall.value = false;
  if (value === true) {
    window.location.reload();
  }
}

if (
  import.meta.client &&
  config.public.analyticsKey &&
  isAnalyticsAllowedCookie.value &&
  analyticsService.value === GOOGLE_ANALYTICS
) {
  initialize(config.public.analyticsKey);
}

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
    if (titleChunk && config.public.siteTitle) {
      return `${titleChunk} | ${config.public.siteTitle}`;
    } else if (titleChunk) {
      return titleChunk;
    } else if (config.public.siteTitle) {
      return config.public.siteTitle;
    } else {
      return "Catalogue";
    }
  },
  script:
    config.public.analyticsKey &&
    isAnalyticsAllowedCookie.value &&
    analyticsService.value &&
    scriptMap[analyticsService.value]
      ? [
          {
            src: scriptMap[analyticsService.value],
            async: true,
            tagPosition: "bodyClose",
          },
        ]
      : [],
});
</script>

<template>
  <div class="overflow-x-clip min-h-screen bg-base-gradient relative">
    <div
      class="absolute top-0 left-0 z-10 w-screen h-screen overflow-hidden opacity-background-gradient"
    >
      <BackgroundGradient class="z-10" />
    </div>
    <div class="z-30 relative min-h-screen flex flex-col">
      <main class="grow flex flex-col">
        <BottomModal
          :show="showCookieWall"
          :full-screen="false"
          button-alignment="right"
        >
          <section
            class="bg-white py-9 lg:px-12.5 px-4 text-gray-900 xl:rounded-base"
          >
            <h2 class="mb-5 uppercase text-heading-4xl font-display">
              Cookies 🍪🍪🍪
            </h2>
            <div class="mb-5 prose max-w-none">
              We use cookies and similar technologies to enhance your browsing
              experience, analyze website traffic, and personalize content. By
              clicking "Accept," you consent to the use of cookies.
            </div>
            <div class="mb-5 prose max-w-none">
              We value your privacy and are committed to protecting your
              personal information. Our use of cookies is solely for improving
              your experience on our website and ensuring its functionality. We
              do not sell or share your data with third parties.
            </div>
            <div class="flex gap-2">
              <Button @click="setAnalyticsCookie(true)" type="secondary"
                >Accept</Button
              >
              <Button @click="setAnalyticsCookie(false)" type="tertiary"
                >Reject</Button
              >
            </div>
          </section>
        </BottomModal>
        <SignInForm v-if="isSignInRequired" />
        <slot v-else>
          <NuxtPage />
        </slot>
      </main>
    </div>
  </div>
</template>
