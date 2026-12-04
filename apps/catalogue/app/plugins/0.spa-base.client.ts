import { defineNuxtPlugin, useRuntimeConfig } from "#imports";
import { firstPathSegment } from "../utils/schema";
import { isSpaBuild } from "../composables/useSchema";

// order -100: the router plugin reads app.baseURL when it runs, so this must run first
export default defineNuxtPlugin({
  name: "spa-base",
  order: -100,
  setup() {
    if (isSpaBuild()) {
      useRuntimeConfig().app.baseURL = `/${firstPathSegment(
        window.location.pathname
      )}/catalogue/`;
    }
  },
});
