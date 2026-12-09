import { useRuntimeConfig } from "#app";
import { parseSpaPath } from "../utils/spaPath";

/**
 * The schema the catalogue reads its data from. The server rendered catalogue
 * is configured with one schema, the single page app in the jar takes it from
 * the url so it can be opened on any schema.
 */
export function useCatalogueSchema(): string {
  const config = useRuntimeConfig();
  if (config.public.spa && import.meta.client) {
    const schema = parseSpaPath(window.location.pathname)?.schema;
    if (schema) {
      return schema;
    }
  }
  return config.public.schema as string;
}
