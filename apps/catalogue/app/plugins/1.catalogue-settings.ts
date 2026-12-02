import { defineNuxtPlugin, useState, useSchema } from "#imports";
import { catalogueEnv } from "../composables/useCatalogueSettings";
import { isSpaBuild } from "../composables/useSchema";
import {
  loadCatalogueSettings,
  type CatalogueSettings,
} from "../utils/catalogueSettings";

// awaited here so the settings exist before the first render and before route middleware
export default defineNuxtPlugin(async () => {
  const settings = useState<CatalogueSettings | null>(
    "catalogue-settings",
    () => null
  );
  if (!settings.value) {
    settings.value = await loadCatalogueSettings(
      useSchema(),
      catalogueEnv(),
      isSpaBuild()
    );
  }
});
