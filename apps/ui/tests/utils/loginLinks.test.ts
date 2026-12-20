import { afterEach, describe, expect, it } from "vitest";
import {
  afterReauthenticationUrl,
  oidcLoginUrl,
} from "../../app/util/loginLinks";

describe.each([
  ["a base path", "/a/b", "/a/b"],
  ["the root", "", ""],
])("sign-in links with %s", (_name, basePath, prefix) => {
  afterEach(() => {
    delete window.MOLGENIS_BASE_PATH;
  });

  it("sends the user to the single sign-on login of the backend", () => {
    window.MOLGENIS_BASE_PATH = basePath;
    expect(oidcLoginUrl("https://host/a/b/apps/ui/pet%20store")).toBe(
      `${prefix}/oidc-login?redirect=https://host/a/b/apps/ui/pet%20store`
    );
  });

  it("sends a re-authenticated window without opener to the site root", () => {
    window.MOLGENIS_BASE_PATH = basePath;
    expect(afterReauthenticationUrl()).toBe(`${prefix}/`);
  });
});
