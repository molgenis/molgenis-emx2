import { defineNuxtConfig } from "nuxt/config";
import { apiBase } from "../dev-env.js";

const isSpa = process.env.NUXT_PUBLIC_IS_SSR === "false";

export default defineNuxtConfig({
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
      ...(isSpa ? {} : { analyticsKey: "", analyticsProvider: "" }),
      analyticsDomain: "",
      cohortOnly: false,
      schema: "catalogue-demo",
      apiBase: apiBase("https://emx2.dev.molgenis.org/"),
    },
  },
  imports: {
    transform: {
      // exclude
      exclude: [/\bmetadata-utils\b/],
    },
  },
  vite: { define: { __IS_SPA__: JSON.stringify(isSpa) } },
  router: { options: { hashMode: false } },
  nitro: {
    output: { dir: isSpa ? ".output" : ".output-ssr" },
    prerender: {
      ignore: ["/_tailwind/"],
    },
  },
  pinia: {
    storesDirs: ["./app/stores/**"],
  },
  app: {
    cdnURL: isSpa ? "/apps/catalogue/" : "",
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
