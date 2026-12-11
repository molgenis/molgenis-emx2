import { defineEventHandler, setResponseHeader } from "h3";
import { useRuntimeConfig } from "#imports";

/**
 * With NUXT_PUBLIC_PRIVATE_CATALOGUE=true pages are rendered in the browser only (as
 * with the `ssr: false` route rule), so their data is fetched by the browser
 * from the backend and never passes through, or is cached by, the Nuxt server.
 *
 * Nuxt's own `ssr: false` is fixed at build time; this is read when the server
 * starts, so the same image can run as a server rendered or a private catalogue.
 * It runs in Nitro for every page request, before the renderer chooses between
 * the SSR and the SPA renderer; route middleware in app/ runs too late for that.
 */
export default defineEventHandler((event) => {
  if (useRuntimeConfig(event).public.privateCatalogue !== true) return;
  event.context.nuxt = { ...event.context.nuxt, noSSR: true };
  setResponseHeader(event, "Cache-Control", "private, no-store");
});
