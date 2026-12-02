import { defineNuxtPlugin, useState, useSchema } from "#imports";
import { catalogueEnv } from "../composables/useCatalogueSettings";
import { isSpaBuild } from "../composables/useSchema";
import {
  loadCatalogueSettings,
  type CatalogueSettings,
} from "../utils/catalogueSettings";
import { loginTargetForDenied } from "../utils/loginRedirect";

// awaited here so the settings exist before the first render and before route middleware
export default defineNuxtPlugin(async () => {
  const settings = useState<CatalogueSettings | null>(
    "catalogue-settings",
    () => null
  );
  if (settings.value) {
    return;
  }
  let loginTarget: string | null = null;
  settings.value = await loadCatalogueSettings(
    useSchema(),
    catalogueEnv(),
    isSpaBuild(),
    async (error) => {
      if (!isSpaBuild()) {
        return;
      }
      try {
        loginTarget = await loginTargetForDenied(
          error,
          window.location.pathname,
          window.location.search
        );
      } catch (sessionError) {
        console.error("Could not read the session", sessionError);
      }
    }
  );
  if (loginTarget) {
    window.location.assign(loginTarget);
    // stop here: no page fetch may run while the browser leaves for the login
    await new Promise(() => {});
  }
});
