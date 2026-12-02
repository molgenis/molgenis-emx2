// useCookie JSON-decodes the stored "true" into the boolean true
export function hasAnalyticsConsent(consentCookie: unknown): boolean {
  return consentCookie === true || consentCookie === "true";
}

export function gtagIdToLoad(
  analyticsKey: string,
  analyticsProvider: string,
  consentCookie: unknown
): string | null {
  return analyticsKey &&
    analyticsProvider === "google-analytics" &&
    hasAnalyticsConsent(consentCookie)
    ? analyticsKey
    : null;
}
