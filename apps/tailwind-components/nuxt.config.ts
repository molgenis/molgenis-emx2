// https://nuxt.com/docs/api/configuration/nuxt-config
import { defineNuxtConfig } from "nuxt/config";
import * as fs from "fs";
import { resolve } from "path";
import { fileURLToPath } from "url";
import { apiBase } from "../dev-env.js";

const sourceCodeMapPath = resolve("./sourceCodeMap.json");
const sourceCodeMap = fs.existsSync(sourceCodeMapPath)
  ? JSON.parse(fs.readFileSync(sourceCodeMapPath, "utf-8"))
  : { none: "none" };

export default defineNuxtConfig({
  devtools: { enabled: true },
  experimental: {
    watcher: "parcel",
  },
  modules: [
    "@nuxt/test-utils/module",
    "floating-vue/nuxt",
    "@nuxtjs/tailwindcss",
    "nuxt-monaco-editor",
  ],
  ignore: [
    ".gradle/**",
    ".git/**",
    "node_modules/**",
    "dist/**",
    "coverage/**",
  ],
  imports: {
    autoImport: false,
  },
  components: [
    {
      path: fileURLToPath(new URL("./app/components/global", import.meta.url)),
      global: true,
      extensions: ["vue"],
    },
    {
      path: fileURLToPath(new URL("./app/components", import.meta.url)),
      extensions: ["vue"],
    },
  ],
  tailwindcss: {
    cssPath: "~/assets/css/main.css",
    configPath: "~/tailwind.config.js",
  },

  ssr: process.env.NUXT_PUBLIC_IS_SSR === "false" ? false : true,

  router: {
    options:
      process.env.NUXT_PUBLIC_IS_SSR === "false"
        ? {
            hashMode: true,
          }
        : {},
  },

  nitro: {
    prerender: {
      ignore: ["/_tailwind/"],
    },
  },

  app: {
    head: {
      htmlAttrs: {
        "data-theme": "",
      },
    },
  },

  runtimeConfig: {
    public: {
      apiBase: apiBase(
        process.env.CI
          ? "http://localhost:8080/"
          : "https://emx2.dev.molgenis.org/"
      ),
      sourceCodeMap: sourceCodeMap,
    },
  },

  compatibilityDate: "2024-08-23",
});
