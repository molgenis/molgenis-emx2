import { afterEach, describe, expect, test, vi } from "vitest";
import { mount } from "@vue/test-utils";
import Molgenis from "./Molgenis.vue";
import { MenuItem } from "../../Interfaces/MenuItem";

vi.mock("axios", () => ({
  default: {
    get: vi.fn().mockResolvedValue({ data: [] }),
    post: vi.fn().mockResolvedValue({ data: { data: { _settings: [] } } }),
    // add other axios methods if needed
  },
  get: vi.fn().mockResolvedValue({ data: [] }),
  post: vi.fn().mockResolvedValue({ data: { data: { _settings: [] } } }),
}));

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("Molgenis component", () => {
  describe("rewriteHref", () => {
    test("simple app names such as 'tables' are rewritten as /schemaname/tables/", () => {
      const items = [
        {
          label: "Tables",
          href: "tables",
          submenu: [],
        },
      ] as MenuItem[];
      vi.stubGlobal("location", { pathname: "/my-schema/tables#/" });

      const wrapper = mount(Molgenis, {
        props: {
          title: "Test Title",
          menuItems: items,
        },
        mocks: { $route: { path: "/my-schema/tables#/" } },
      });

      expect(wrapper.html()).toContain([
        '<li class="nav-item dropdown"><a class="nav-link" href="/my-schema/tables/" target="_self">Tables</a></li>',
      ]);
    });

    test("app names with parameters such as 'pages/#/mypage' are rewritten as /schemaname/pages/#/mypage", async () => {
      const items = [
        {
          label: "Pages",
          href: "pages/#/mypage",
          submenu: [],
        },
      ];
      vi.stubGlobal("location", { pathname: "/my-schema/pages/#/mypage" });

      const wrapper = await mount(Molgenis, {
        props: {
          title: "Test Title",
          menuItems: items,
        },
      });

      expect(wrapper.html()).toContain([
        '<li class="nav-item dropdown"><a class="nav-link" href="/my-schema/pages/#/mypage" target="_self">Pages</a></li>',
      ]);
    });

    test("app names with 'wrong' has parameters such as 'pages#/mypage' are rewritten as /schemaname/pages/#/mypage", () => {
      const items = [
        {
          label: "Pages",
          href: "pages#/mypage",
          submenu: [],
        },
      ];

      vi.stubGlobal("location", { pathname: "/my-schema/pages/#/mypage" });

      const wrapper = mount(Molgenis, {
        props: {
          title: "Test Title",
          menuItems: items,
        },
      });

      expect(wrapper.html()).toContain([
        '<li class="nav-item dropdown"><a class="nav-link" href="/my-schema/pages/#/mypage" target="_self">Pages</a></li>',
      ]);
    });
  });
});

describe("Molgenis component under a base path", () => {
  const setBasePath = (basePath: string | undefined) => {
    window.MOLGENIS_BASE_PATH = basePath;
  };

  afterEach(() => {
    setBasePath(undefined);
  });

  test.each([
    ["a path with two parts", "/a/b", "/a/b/pet%20store/tables/"],
    ["the root", "", "/pet%20store/tables/"],
    ["an absent value", undefined, "/pet%20store/tables/"],
  ])(
    "takes the schema from the address and puts the path before the menu links for %s",
    (_name, basePath, expectedHref) => {
      setBasePath(basePath);
      vi.stubGlobal("location", {
        pathname: `${basePath ?? ""}/pet%20store/tables/`,
        search: "",
        hash: "",
      });

      const wrapper = mount(Molgenis, {
        props: {
          menuItems: [{ label: "Tables", href: "tables", submenu: [] }],
        },
      });

      expect(wrapper.find("a.nav-link").attributes("href")).toBe(expectedHref);
    }
  );

  test("leaves the menu alone on an app page without a schema", () => {
    setBasePath("/a/b");
    vi.stubGlobal("location", {
      pathname: "/a/b/apps/tables/",
      search: "",
      hash: "",
    });

    const wrapper = mount(Molgenis, {
      props: {
        menuItems: [{ label: "Tables", href: "tables", submenu: [] }],
      },
    });

    expect(wrapper.find("a.nav-link").attributes("href")).toBe(
      "/a/b/apps/tables"
    );
  });

  test("shows the schema and app in the breadcrumb, without the parts of the path", () => {
    setBasePath("/a/b");
    vi.stubGlobal("location", {
      pathname: "/a/b/pet%20store/tables/",
      search: "",
      hash: "",
    });

    const wrapper = mount(Molgenis, {
      props: { menuItems: [] },
    });

    const crumbs = wrapper.findAll("li.breadcrumb-item > .atag > a");
    expect(crumbs.map((crumb) => crumb.text())).toEqual([
      "pet store",
      "tables",
    ]);
    expect(crumbs[0]?.attributes("href")).toBe("/a/b/pet store/index");
    expect(
      wrapper
        .findAll(".dropdown-item")
        .find((item) => item.text() === "list all databases")
        ?.attributes("href")
    ).toBe("/a/b/apps/central/");
  });
});
