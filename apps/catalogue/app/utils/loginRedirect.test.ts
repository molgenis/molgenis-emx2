import { describe, it, expect, vi, afterEach } from "vitest";
import { loginTargetForDenied } from "./loginRedirect";
import { loadCatalogueSettings, type CatalogueEnv } from "./catalogueSettings";

// shape of ofetch's error for the backend's 404 "Schema 'x' unknown. Might you need to sign in or ask permission?"
const notFound = Object.assign(new Error("404"), { statusCode: 404 });
const serverError = Object.assign(new Error("500"), { statusCode: 500 });

function stubSession(email: string) {
  const fetchStub = vi
    .fn()
    .mockResolvedValue({ data: { _session: { email } } });
  vi.stubGlobal("$fetch", fetchStub);
  return fetchStub;
}

afterEach(() => vi.unstubAllGlobals());

describe("loginTargetForDenied", () => {
  it("sends an anonymous user to the ui login with the path they asked for", async () => {
    stubSession("anonymous");
    expect(
      await loginTargetForDenied(
        notFound,
        "/catalogue-demo/catalogue/x/variables",
        ""
      )
    ).toEqual(
      "/apps/ui/login?redirectTo=/catalogue-demo/catalogue/x/variables"
    );
  });

  it("keeps the query string, encoded so it stays inside redirectTo", async () => {
    stubSession("anonymous");
    expect(
      await loginTargetForDenied(
        notFound,
        "/s/catalogue/all/variables",
        "?a=1&b=2"
      )
    ).toEqual(
      "/apps/ui/login?redirectTo=/s/catalogue/all/variables%3Fa%3D1%26b%3D2"
    );
  });

  it("reads the session from the database api, not the denied schema", async () => {
    const fetchStub = stubSession("anonymous");
    await loginTargetForDenied(notFound, "/s/catalogue", "");
    expect(fetchStub.mock.calls[0]![0]).toEqual("/api/graphql");
  });

  it("does not redirect a signed-in user without view rights", async () => {
    stubSession("viewer@example.org");
    expect(await loginTargetForDenied(notFound, "/s/catalogue", "")).toEqual(
      null
    );
  });

  it("does not redirect on an error that is not a denied schema", async () => {
    const fetchStub = stubSession("anonymous");
    expect(await loginTargetForDenied(serverError, "/s/catalogue", "")).toEqual(
      null
    );
    expect(fetchStub).not.toHaveBeenCalled();
  });
});

describe("loadCatalogueSettings and a schema without the catalogue model", () => {
  const env: CatalogueEnv = {
    theme: "",
    logo: "",
    siteTitle: "",
    cohortOnly: false,
    analyticsKey: "",
    analyticsProvider: "",
    analyticsDomain: "",
  };

  it("reports no error when the schema is viewable, so nothing redirects", async () => {
    vi.stubGlobal(
      "$fetch",
      vi.fn().mockResolvedValue({ data: { _settings: [] } })
    );
    const onError = vi.fn();
    await loadCatalogueSettings("s1", env, true, onError);
    expect(onError).not.toHaveBeenCalled();
  });

  it("hands a failed fetch to onError and still returns settings", async () => {
    vi.spyOn(console, "error").mockImplementation(() => {});
    vi.stubGlobal("$fetch", vi.fn().mockRejectedValue(notFound));
    const onError = vi.fn();
    const settings = await loadCatalogueSettings("s1", env, true, onError);
    expect(onError).toHaveBeenCalledWith(notFound);
    expect(settings.theme).toEqual("molgenis");
  });
});
