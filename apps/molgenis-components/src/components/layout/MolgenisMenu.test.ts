import { afterEach, describe, expect, test, vi } from "vitest";
import { mount } from "@vue/test-utils";
import MolgenisMenu from "./MolgenisMenu.vue";

const setBasePath = (basePath: string | undefined) => {
  window.MOLGENIS_BASE_PATH = basePath;
};

afterEach(() => {
  setBasePath(undefined);
  vi.unstubAllGlobals();
});

describe("MolgenisMenu links", () => {
  test.each([
    ["a path with two parts", "/a/b", "/a/b/pet%20store/tables", "/a/b/"],
    ["the root", "", "/pet%20store/tables", "/"],
    ["an absent value", undefined, "/pet%20store/tables", "/"],
  ])(
    "put the schema and the base path before a relative link, for %s",
    (_name, basePath, expectedHref, expectedHome) => {
      setBasePath(basePath);
      vi.stubGlobal("location", {
        pathname: `${basePath ?? ""}/pet%20store/tables/`,
      });

      const wrapper = mount(MolgenisMenu, {
        props: {
          logo: "logo.png",
          items: [
            { label: "Tables", href: "tables" },
            { label: "Other", href: "/other-app/" },
          ],
        },
      });

      const links = wrapper.findAll("a.nav-link");
      expect(links[0]?.attributes("href")).toBe(expectedHref);
      expect(links[1]?.attributes("href")).toBe("/other-app/");
      expect(wrapper.find("a.navbar-brand").attributes("href")).toBe(
        expectedHome
      );
    }
  );

  test.each([
    ["a path with two parts", "/a/b", "/a/b/apps/central/"],
    ["the root", "", "/apps/central/"],
    ["an absent value", undefined, "/apps/central/"],
  ])(
    "put the base path in place of the placeholder, in an item and a submenu item, for %s",
    async (_name, basePath, expectedHref) => {
      setBasePath(basePath);
      vi.stubGlobal("location", {
        pathname: `${basePath ?? ""}/pet%20store/tables/`,
      });

      const wrapper = mount(MolgenisMenu, {
        props: {
          items: [
            { label: "Central", href: "{basePath}/apps/central/" },
            {
              label: "More",
              href: "",
              submenu: [
                { label: "Central sub", href: "{basePath}/apps/central/" },
              ],
            },
          ],
        },
      });

      expect(wrapper.find("a.nav-link").attributes("href")).toBe(expectedHref);
      await wrapper.find("button.nav-link").trigger("click");
      expect(wrapper.find("a.dropdown-item").attributes("href")).toBe(
        expectedHref
      );
    }
  );
});
