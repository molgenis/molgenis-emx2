import { describe, expect, test } from "vitest";
import { withCdnURL } from "../../../app/utils/withCdnURL";

describe("withCdnURL", () => {
  test("keeps the root path without a cdn url", () => {
    expect(withCdnURL("/_nuxt-styles/img/molgenis.ico", "")).toBe(
      "/_nuxt-styles/img/molgenis.ico"
    );
    expect(withCdnURL("/_nuxt-styles/img/molgenis.ico")).toBe(
      "/_nuxt-styles/img/molgenis.ico"
    );
  });

  test("puts the cdn url in front of the path", () => {
    expect(
      withCdnURL("/_nuxt-styles/img/molgenis.ico", "/apps/catalogue/")
    ).toBe("/apps/catalogue/_nuxt-styles/img/molgenis.ico");
  });
});
