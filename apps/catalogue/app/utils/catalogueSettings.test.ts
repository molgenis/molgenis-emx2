import { describe, it, expect, vi, afterEach } from "vitest";
import { loadCatalogueSettings, type CatalogueEnv } from "./catalogueSettings";
import { gtagIdToLoad } from "./gtag";

const env: CatalogueEnv = {
  theme: "env-theme",
  logo: "env-logo",
  siteTitle: "env-title",
  cohortOnly: false,
  analyticsKey: "env-key",
  analyticsProvider: "site-improve",
  analyticsDomain: "env-domain",
};

function stubSettings(settings: Record<string, string>) {
  const fetchStub = vi.fn().mockResolvedValue({
    data: {
      _settings: Object.entries(settings).map(([key, value]) => ({
        key,
        value,
      })),
    },
  });
  vi.stubGlobal("$fetch", fetchStub);
  return fetchStub;
}

afterEach(() => vi.unstubAllGlobals());

describe("loadCatalogueSettings", () => {
  it("lets a schema setting beat the env var", async () => {
    stubSettings({
      CATALOGUE_THEME: "set-theme",
      CATALOGUE_LOGO_SRC: "set-logo",
      CATALOGUE_SITE_TITLE: "set-title",
      CATALOGUE_COHORT_ONLY: "true",
    });
    const settings = await loadCatalogueSettings("s1", env, false);
    expect(settings).toMatchObject({
      theme: "set-theme",
      logo: "set-logo",
      siteTitle: "set-title",
      cohortOnly: true,
    });
  });

  it("reads the settings of the given schema", async () => {
    const fetchStub = stubSettings({});
    await loadCatalogueSettings("s1", env, false);
    expect(fetchStub.mock.calls[0]![0]).toEqual("/s1/graphql");
  });

  it("falls back to the env var when a setting is absent or empty", async () => {
    stubSettings({
      CATALOGUE_THEME: "",
      CATALOGUE_SITE_TITLE: "",
      CATALOGUE_LOGO_SRC: "",
    });
    const settings = await loadCatalogueSettings("s1", env, false);
    expect(settings).toMatchObject({
      theme: "env-theme",
      logo: "env-logo",
      siteTitle: "env-title",
    });
  });

  it("falls back to the env on a failed fetch instead of throwing", async () => {
    const consoleError = vi
      .spyOn(console, "error")
      .mockImplementation(() => {});
    vi.stubGlobal("$fetch", vi.fn().mockRejectedValue(new Error("500")));
    const settings = await loadCatalogueSettings("s1", env, false);
    expect(settings).toMatchObject({
      theme: "env-theme",
      siteTitle: "env-title",
    });
    expect(consoleError).toHaveBeenCalled();
    consoleError.mockRestore();
  });

  it("falls back to the env on a GraphQL error response", async () => {
    const consoleError = vi
      .spyOn(console, "error")
      .mockImplementation(() => {});
    vi.stubGlobal("$fetch", vi.fn().mockResolvedValue({ errors: [{}] }));
    const settings = await loadCatalogueSettings("s1", env, false);
    expect(settings.theme).toEqual("env-theme");
    consoleError.mockRestore();
  });

  it("falls back to the default when setting and env var are both empty", async () => {
    stubSettings({});
    const settings = await loadCatalogueSettings(
      "s1",
      { ...env, theme: "", logo: "", siteTitle: "" },
      false
    );
    expect(settings).toMatchObject({
      theme: "molgenis",
      logo: "",
      siteTitle: "MOLGENIS",
    });
  });

  it.each([
    ["true", true],
    ["false", false],
    ["TRUE", false],
    ["1", false],
    ["", false],
  ])("treats cohortOnly setting %j as %s", async (value, expected) => {
    stubSettings({ CATALOGUE_COHORT_ONLY: value });
    const settings = await loadCatalogueSettings("s1", env, false);
    expect(settings.cohortOnly).toEqual(expected);
  });

  it.each([[{}], [{ CATALOGUE_COHORT_ONLY: "" }]])(
    "uses the env cohortOnly when the setting is absent or empty: %j",
    async (rows) => {
      stubSettings(rows);
      const settings = await loadCatalogueSettings(
        "s1",
        { ...env, cohortOnly: true },
        false
      );
      expect(settings.cohortOnly).toEqual(true);
    }
  );

  it("SPA reads the analytics id and cookie wall from the settings, never the env key", async () => {
    stubSettings({
      ANALYTICS_ID: "G-RUNTIME",
      ANALYTICS_COOKIE_WALL_CONTENT: "<b>hi</b>",
    });
    const settings = await loadCatalogueSettings("s1", env, true);
    expect(settings).toMatchObject({
      analyticsKey: "G-RUNTIME",
      analyticsProvider: "google-analytics",
      analyticsCookieWallContent: "<b>hi</b>",
    });
  });

  it("SPA has no analytics id when the setting is absent, whatever the env key", async () => {
    stubSettings({});
    const settings = await loadCatalogueSettings("s1", env, true);
    expect(settings.analyticsKey).toEqual("");
  });

  it("SSR keeps the env analytics config", async () => {
    stubSettings({ ANALYTICS_ID: "G-RUNTIME" });
    const settings = await loadCatalogueSettings("s1", env, false);
    expect(settings).toMatchObject({
      analyticsKey: "env-key",
      analyticsProvider: "site-improve",
      analyticsDomain: "env-domain",
    });
  });
});

describe("gtagIdToLoad", () => {
  it.each([
    ["the boolean useCookie decodes", true],
    ["the string", "true"],
  ])(
    "returns the id when set, google, and consent is %s",
    (_label, consent) => {
      expect(gtagIdToLoad("G-1", "google-analytics", consent)).toEqual("G-1");
    }
  );

  it.each([
    ["no id", "", "google-analytics", true],
    ["no consent", "G-1", "google-analytics", undefined],
    ["null consent", "G-1", "google-analytics", null],
    ["rejected consent", "G-1", "google-analytics", false],
    ["rejected consent string", "G-1", "google-analytics", "false"],
    ["another provider", "G-1", "site-improve", true],
  ])("returns null with %s", (_label, id, provider, consent) => {
    expect(gtagIdToLoad(id, provider, consent)).toEqual(null);
  });
});
