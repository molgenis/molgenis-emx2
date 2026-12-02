<script setup lang="ts">
import { useCookie, useHead } from "#app";
import {
  useGtag,
  useCartStore,
  useTheme,
  useCatalogueSettings,
} from "#imports";
import { gtagIdToLoad, hasAnalyticsConsent } from "./utils/gtag";
import { sanitizeHtmlText } from "../../tailwind-components/app/utils/cms/sanitizeHtmlText";
import { computed, ref, type Ref } from "vue";
import BottomModal from "../app/components/BottomModal.vue";
import Button from "../../tailwind-components/app/components/Button.vue";
import BackgroundGradient from "../../tailwind-components/app/components/BackgroundGradient.vue";
import type { analyticsService } from "../interfaces/types";

const theme = useTheme();
const settings = useCatalogueSettings();
const { initialize } = useGtag();

useCartStore();

const GOOGLE_ANALYTICS: analyticsService = "google-analytics";
const SITE_IMPROVE: analyticsService = "site-improve";
const PIWIK_PRO: analyticsService = "piwik-pro";

const scriptMap: Record<analyticsService, string> = {
  [GOOGLE_ANALYTICS]: `https://www.googletagmanager.com/gtag/js?id=${settings.analyticsKey}`,
  [SITE_IMPROVE]: `https://siteimproveanalytics.com/js/siteanalyze_${settings.analyticsKey}.js`,
  [PIWIK_PRO]: `https://${settings.analyticsDomain}/${settings.analyticsKey}.js`,
};

const analyticsService: Ref<analyticsService | undefined> = computed(() => {
  const profiderFromConfig = settings.analyticsProvider;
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
  !!(settings.analyticsKey && isAnalyticsAllowedCookie.value === undefined)
);

function setAnalyticsCookie(value: boolean) {
  isAnalyticsAllowedCookie.value = value.toString();
  showCookieWall.value = false;
  if (value === true) {
    window.location.reload();
  }
}

const gtagId = gtagIdToLoad(
  settings.analyticsKey,
  settings.analyticsProvider,
  isAnalyticsAllowedCookie.value
);
if (import.meta.client && gtagId) {
  initialize(gtagId);
}

const faviconHref = `/_nuxt-styles/img/${settings.theme}.ico`;
useHead({
  htmlAttrs: { "data-theme": theme },
  link: [{ rel: "icon", href: faviconHref }],
  titleTemplate: (titleChunk) => {
    if (titleChunk && settings.siteTitle) {
      return `${titleChunk} | ${settings.siteTitle}`;
    } else if (titleChunk) {
      return titleChunk;
    } else if (settings.siteTitle) {
      return settings.siteTitle;
    } else {
      return "Catalogue";
    }
  },
  script:
    settings.analyticsKey &&
    hasAnalyticsConsent(isAnalyticsAllowedCookie.value) &&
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
            <div
              v-if="settings.analyticsCookieWallContent"
              class="mb-5 prose max-w-none"
              v-html="sanitizeHtmlText(settings.analyticsCookieWallContent)"
            />
            <template v-else>
              <div class="mb-5 prose max-w-none">
                We use cookies and similar technologies to enhance your browsing
                experience, analyze website traffic, and personalize content. By
                clicking "Accept," you consent to the use of cookies.
              </div>
              <div class="mb-5 prose max-w-none">
                We value your privacy and are committed to protecting your
                personal information. Our use of cookies is solely for improving
                your experience on our website and ensuring its functionality.
                We do not sell or share your data with third parties.
              </div>
            </template>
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
        <slot>
          <NuxtPage />
        </slot>
      </main>
    </div>
  </div>
</template>
