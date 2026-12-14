const baseURL = process.env.NUXT_APP_BASE_URL || "/";

export default defineNuxtConfig({
  extends: ["../tailwind-components"],
  ssr: false,
  devtools: { enabled: true },
  app: {
    head: {
      link: [
        {
          key: "favicon",
          rel: "icon",
          type: "image/x-icon",
          href: `${baseURL}favicon.ico`,
        },
      ],
    },
  },
  runtimeConfig: {
    logLevel: 4,
  },

  tailwindcss: {
    cssPath: "../tailwind-components/app/assets/css/main.css",
    configPath: "../tailwind-components/tailwind.config.js",
  },
  modules: ["@pinia/nuxt"],
});
