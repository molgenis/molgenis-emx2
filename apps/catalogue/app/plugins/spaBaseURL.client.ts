import { defineNuxtPlugin, useRuntimeConfig } from "#app";
import { parseSpaPath } from "../utils/spaPath";

/**
 * The single page app is served at /<schema>/catalogue for any schema, so
 * its base url is only known in the browser. Set it before the router starts,
 * so routes, links and navigation all resolve against the path it is served at
 * instead of the base url `/` from build time.
 */
export default defineNuxtPlugin({
  name: "catalogue:spa-base-url",
  // run before the "nuxt:router" plugin, which reads the base url at order -20
  order: -25,
  setup() {
    const config = useRuntimeConfig();
    if (!config.public.spa) {
      return;
    }
    const spaPath = parseSpaPath(window.location.pathname);
    if (spaPath) {
      config.app.baseURL = spaPath.basePath;
    }
  },
});
