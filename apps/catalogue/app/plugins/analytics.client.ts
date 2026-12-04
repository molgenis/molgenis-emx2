import { hasAnalyticsConsent } from "../utils/gtag";
import { defineNuxtPlugin, useCookie, useSchema } from "#imports";
import { setupAnalytics } from "../../../emx2-analytics/src/lib/analytics";
import {
  isProviderId,
  type Provider,
} from "../../../emx2-analytics/src/types/Provider";

export default defineNuxtPlugin((nuxtApp) => {
  nuxtApp.hook("page:loading:end", () => {
    const schema = useSchema();
    const analyticsKey = nuxtApp.$config.public.analyticsKey;
    const analyticsProvider = nuxtApp.$config.public.analyticsProvider;
    const isAnalyticsAllowedCookie = useCookie("mg_allow_analytics");
    if (
      schema &&
      analyticsKey &&
      analyticsProvider &&
      hasAnalyticsConsent(isAnalyticsAllowedCookie.value) &&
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
