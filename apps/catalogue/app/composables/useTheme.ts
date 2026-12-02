import { useRoute } from "#app";
import { useCatalogueSettings } from "./useCatalogueSettings";

export function useTheme() {
  return (useRoute().query.theme as string) ?? useCatalogueSettings().theme;
}
