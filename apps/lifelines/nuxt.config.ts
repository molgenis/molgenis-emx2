import { defineNuxtConfig } from "nuxt/config";

export default defineNuxtConfig({
  extends: ["../tailwind-components"],
  ssr: false,
  router: {
    options: {
      hashMode: true,
    },
  },
  devtools: { enabled: true },
  runtimeConfig: {
    public: {
      // Database with the catalogue, override with NUXT_PUBLIC_SCHEMA
      schema: "ll_demo",
      // Database with the orders, override with NUXT_PUBLIC_ORDERS_SCHEMA
      ordersSchema: "LifelinesOrders",
    },
  },
  tailwindcss: {
    cssPath: "../tailwind-components/app/assets/css/main.css",
    configPath: "../tailwind-components/tailwind.config.js",
  },
});
