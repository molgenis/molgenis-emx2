import { describe, expect, test } from "vitest";
import { oidcLoginUrl } from "../../../app/utils/oidcLogin";

describe("oidcLoginUrl", () => {
  test("passes a path on this host on as the redirect", () => {
    expect(oidcLoginUrl("/all/collections?page=2")).toBe(
      "/_login?redirect=%2Fall%2Fcollections%3Fpage%3D2"
    );
  });

  test("redirects to the home page when no redirect is given", () => {
    expect(oidcLoginUrl(undefined)).toBe("/_login?redirect=%2F");
  });

  test("does not pass on a url to another host", () => {
    expect(oidcLoginUrl("https://evil.example/steal")).toBe(
      "/_login?redirect=%2F"
    );
    expect(oidcLoginUrl("//evil.example/steal")).toBe("/_login?redirect=%2F");
  });
});
