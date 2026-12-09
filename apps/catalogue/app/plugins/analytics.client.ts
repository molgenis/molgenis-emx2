import { defineNuxtPlugin, useCookie } from "#imports";
import { setupAnalytics } from "../../../emx2-analytics/src/lib/analytics";
import {
  isProviderId,
  type Provider,
} from "../../../emx2-analytics/src/types/Provider";
import { useCatalogueSchema } from "../composables/useCatalogueSchema";

export default defineNuxtPlugin((nuxtApp) => {
  const schema = useCatalogueSchema();
  nuxtApp.hook("page:loading:end", () => {
    const analyticsKey = nuxtApp.$config.public.analyticsKey;
    const analyticsProvider = nuxtApp.$config.public.analyticsProvider;
    const isAnalyticsAllowedCookie = useCookie("mg_allow_analytics");
    if (
      schema &&
      analyticsKey &&
      analyticsProvider &&
      isAnalyticsAllowedCookie.value === "true" &&
      isProviderId(analyticsProvider)
    ) {
      console.log("Setup Analytics for: " + schema);
      const providers: Provider[] = [
        { id: analyticsProvider, options: { analyticsKey } },
      ];
      setupAnalytics(schema, providers);
    }
  });
});
