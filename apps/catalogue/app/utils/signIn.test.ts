import { describe, expect, test } from "vitest";
import { isSignedIn, oidcSignInUrl } from "./signIn";

describe("isSignedIn", () => {
  test("is true for a user", () => {
    expect(isSignedIn("user@example.org")).toBe(true);
  });

  test("is false for the anonymous user", () => {
    expect(isSignedIn("anonymous")).toBe(false);
  });

  test("is false without a session email", () => {
    expect(isSignedIn(undefined)).toBe(false);
    expect(isSignedIn(null)).toBe(false);
    expect(isSignedIn("")).toBe(false);
  });
});

describe("oidcSignInUrl", () => {
  test("encodes the page to return to, with its query", () => {
    expect(
      oidcSignInUrl("https://example.org/cat/catalogue/all/collections?a=1&b=2")
    ).toBe(
      "/oidc-login?redirect=https%3A%2F%2Fexample.org%2Fcat%2Fcatalogue%2Fall%2Fcollections%3Fa%3D1%26b%3D2"
    );
  });
});
