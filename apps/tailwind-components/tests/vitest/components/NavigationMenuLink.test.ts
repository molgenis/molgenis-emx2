import { mountSuspended } from "@nuxt/test-utils/runtime";
import { afterEach, describe, expect, it, vi } from "vitest";
import { useRouter } from "#imports";
import NavigationMenuLink from "../../../app/components/NavigationMenuLink.vue";
import type { MenuItem } from "../../../types/types";

async function renderAndClick(item: Omit<MenuItem, "label">) {
  const push = vi.spyOn(useRouter(), "push").mockResolvedValue(undefined);
  const wrapper = await mountSuspended(NavigationMenuLink, {
    props: { item: { label: "Link", ...item }, linkClass: "" },
  });
  const anchor = wrapper.find("a");
  // runs after the link's own click handler, stops the test DOM from loading the page
  anchor.element.addEventListener("click", (event) => event.preventDefault());
  await anchor.trigger("click");
  return {
    href: anchor.attributes("href"),
    routerNavigations: push.mock.calls.map(([to]) => to),
  };
}

describe("NavigationMenuLink", () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("renders spaLink as a client-side route without base path", async () => {
    expect(
      await renderAndClick({ location: "/pet store/Pet", linkType: "spaLink" })
    ).toEqual({
      href: "/pet store/Pet",
      routerNavigations: ["/pet store/Pet"],
    });
  });

  it("prefixes internalPageLink with the server root", async () => {
    expect(
      await renderAndClick({
        location: "pet store/schema",
        linkType: "internalPageLink",
      })
    ).toEqual({ href: "/pet store/schema", routerNavigations: [] });
    expect(
      await renderAndClick({
        location: "/apps/central/",
        linkType: "internalPageLink",
      })
    ).toEqual({ href: "/apps/central/", routerNavigations: [] });
  });

  it("uses externalLink as is", async () => {
    expect(
      await renderAndClick({
        location: "https://www.google.com",
        linkType: "externalLink",
      })
    ).toEqual({ href: "https://www.google.com", routerNavigations: [] });
  });

  it.each([
    "javascript:alert(document.domain)",
    " JavaScript:alert(1)",
    "data:text/html,<script>alert(1)</script>",
    "vbscript:msgbox(1)",
    "not a url",
  ])("does not render an href for unsafe externalLink %s", async (link) => {
    const wrapper = await mountSuspended(NavigationMenuLink, {
      props: {
        item: { label: "Link", location: link, linkType: "externalLink" },
        linkClass: "",
      },
    });
    expect(wrapper.find("a").exists()).toBe(false);
    expect(wrapper.text()).toBe("Link");
  });

  it("treats a link without linkType as spaLink", async () => {
    expect(await renderAndClick({ location: "/pet store/Pet" })).toEqual({
      href: "/pet store/Pet",
      routerNavigations: ["/pet store/Pet"],
    });
  });
});
