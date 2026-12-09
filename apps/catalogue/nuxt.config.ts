import { defineNuxtConfig } from "nuxt/config";
import { apiBase } from "../dev-env.js";

/**
 * The same source is built twice: as the server rendered catalogue that runs in
 * its own container, and with CATALOGUE_SPA=true as a static single page app
 * that is packaged into the jar and served at /<schema>/catalogue.
 */
const isSpa = process.env.CATALOGUE_SPA === "true";

const spaConfig = {
  ssr: false,
  buildDir: ".nuxt-spa",
};
const spaAppConfig = { cdnURL: "/apps/catalogue/" };
const spaNitroConfig = { output: { dir: ".output-spa" } };

export default defineNuxtConfig({
  ...(isSpa ? spaConfig : {}),
  extends: ["../tailwind-components"],
  devtools: { enabled: true },
  modules: [
    "@nuxt/test-utils/module",
    "nuxt-gtag",
    "@pinia/nuxt",
    "floating-vue/nuxt",
    "@nuxtjs/tailwindcss",
  ],
  tailwindcss: {
    cssPath: "../tailwind-components/app/assets/css/main.css",
    configPath: "../tailwind-components/tailwind.config.js",
  },
  runtimeConfig: {
    public: {
      emx2Theme: "molgenis",
      emx2Logo: "",
      siteTitle: "MOLGENIS",
      analyticsKey: "",
      analyticsProvider: "",
      analyticsDomain: "",
      cohortOnly: false,
      schema: "catalogue-demo",
      spa: isSpa,
      apiBase: apiBase("https://emx2.dev.molgenis.org/"),
    },
  },
  imports: {
    transform: {
      // exclude
      exclude: [/\bmetadata-utils\b/],
    },
  },
  nitro: {
    ...(isSpa ? spaNitroConfig : {}),
    prerender: {
      ignore: ["/_tailwind/"],
      // The backend serves index.html for every path in the app, so the static
      // build only needs the app shell, not a copy of it for each page route.
      ...(isSpa ? { crawlLinks: false } : {}),
    },
  },
  pinia: {
    storesDirs: ["./app/stores/**"],
  },
  app: {
    ...(isSpa ? spaAppConfig : {}),
    head: {
      htmlAttrs: {
        "data-theme": "",
      },
    },
  },
  // @ts-ignore // gtag is not in the types
  gtag: {
    initMode: "manual",
  },
});
