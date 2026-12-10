import {
  defineEventHandler,
  getRequestURL,
  setResponseHeader,
  type H3Event,
} from "h3";
import { useRuntimeConfig } from "#imports";

/**
 * Pages of a private catalogue are rendered in the browser only (as with the
 * `ssr: false` route rule), so their data is fetched by the browser from the
 * backend and never passes through, or is cached by, the Nuxt server.
 *
 * A catalogue is private when the schema of this server (NUXT_PUBLIC_SCHEMA) is
 * listed in NUXT_PRIVATE_SCHEMAS, or when the first path segment of the page
 * is listed in NUXT_PRIVATE_CATALOGUES. Both are comma separated lists that are
 * read when the server starts.
 *
 * This runs in Nitro for every page request, before the renderer chooses
 * between the SSR and the SPA renderer; route middleware in app/ runs too late
 * to make that choice.
 */
export default defineEventHandler((event) => {
  if (!isPrivatePage(event)) return;
  event.context.nuxt = { ...event.context.nuxt, noSSR: true };
  setResponseHeader(event, "Cache-Control", "private, no-store");
});

function isPrivatePage(event: H3Event): boolean {
  const config = useRuntimeConfig(event);
  if (toList(config.privateSchemas).includes(config.public.schema as string)) {
    return true;
  }
  const privateCatalogues = toList(config.privateCatalogues);
  return (
    privateCatalogues.length > 0 &&
    privateCatalogues.includes(firstPathSegment(event))
  );
}

function firstPathSegment(event: H3Event): string {
  const segment = getRequestURL(event).pathname.split("/")[1] ?? "";
  try {
    return decodeURIComponent(segment);
  } catch {
    return segment;
  }
}

function toList(value: unknown): string[] {
  const items = Array.isArray(value) ? value : String(value ?? "").split(",");
  return items.map((item) => String(item).trim()).filter(Boolean);
}
