import { describe, expect, it } from "vitest";
import { isProtectedRoute } from "../../app/util/pageAccess";

type Matched = Parameters<typeof isProtectedRoute>[0]["matched"];

function routeWith(...middleware: unknown[]) {
  return {
    matched: middleware.map((name) => ({
      meta: { middleware: name },
    })) as Matched,
  };
}

describe("isProtectedRoute", () => {
  it("should protect admin and manager pages", () => {
    expect(isProtectedRoute(routeWith("admin-only"))).toBe(true);
    expect(isProtectedRoute(routeWith(["manager-only"]))).toBe(true);
  });

  it("should protect a page that is nested in a protected page", () => {
    expect(isProtectedRoute(routeWith("manager-only", undefined))).toBe(true);
  });

  it("should not protect other pages", () => {
    expect(isProtectedRoute(routeWith(undefined))).toBe(false);
    expect(isProtectedRoute(routeWith(["landing-page", () => {}]))).toBe(false);
  });
});
