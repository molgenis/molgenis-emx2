export interface CatalogueEnv {
  theme: string;
  logo: string;
  siteTitle: string;
  cohortOnly: boolean;
  analyticsKey: string;
  analyticsProvider: string;
  analyticsDomain: string;
}

export interface CatalogueSettings extends CatalogueEnv {
  analyticsCookieWallContent: string;
}

interface SettingRow {
  key: string;
  value: string;
}

const KEYS = [
  "CATALOGUE_THEME",
  "CATALOGUE_LOGO_SRC",
  "CATALOGUE_SITE_TITLE",
  "CATALOGUE_COHORT_ONLY",
  "ANALYTICS_ID",
  "ANALYTICS_COOKIE_WALL_CONTENT",
];

export async function loadCatalogueSettings(
  schema: string,
  env: CatalogueEnv,
  isSpa: boolean,
  onError: (error: unknown) => Promise<void> = async () => {}
): Promise<CatalogueSettings> {
  try {
    const response = await $fetch<{
      data: { _settings: SettingRow[] };
    }>(`/${schema}/graphql`, {
      method: "POST",
      body: {
        query: `{_settings(keys: ${JSON.stringify(KEYS)}){ key, value }}`,
      },
    });
    return mergeSettings(response.data._settings, env, isSpa);
  } catch (error) {
    console.error("Could not load the catalogue settings", error);
    await onError(error);
    return mergeSettings([], env, isSpa);
  }
}

function mergeSettings(
  rows: SettingRow[],
  env: CatalogueEnv,
  isSpa: boolean
): CatalogueSettings {
  const setting = (key: string) => rows.find((s) => s.key === key)?.value || "";

  return {
    theme: setting("CATALOGUE_THEME") || env.theme || "molgenis",
    logo: setting("CATALOGUE_LOGO_SRC") || env.logo,
    siteTitle: setting("CATALOGUE_SITE_TITLE") || env.siteTitle || "MOLGENIS",
    cohortOnly: setting("CATALOGUE_COHORT_ONLY")
      ? setting("CATALOGUE_COHORT_ONLY") === "true"
      : env.cohortOnly,
    analyticsKey: isSpa ? setting("ANALYTICS_ID") : env.analyticsKey,
    analyticsProvider: isSpa ? "google-analytics" : env.analyticsProvider,
    analyticsDomain: env.analyticsDomain,
    analyticsCookieWallContent: setting("ANALYTICS_COOKIE_WALL_CONTENT"),
  };
}
