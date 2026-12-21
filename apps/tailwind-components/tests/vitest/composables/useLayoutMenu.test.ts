import { mountSuspended, registerEndpoint } from "@nuxt/test-utils/runtime";
import { readBody } from "h3";
import { clearNuxtData } from "nuxt/app";
import { beforeEach, describe, expect, it } from "vitest";
import { defineComponent, h, ref } from "vue";
import {
  filterMenuForUser,
  useLayoutMenu,
} from "../../../app/composables/useLayoutMenu";
import type { MenuItem } from "../../../types/types";

const menu: MenuItem[] = [
  { label: "Tables", location: "/pet%20store" },
  { label: "Schema", location: "pet%20store/schema", role: "Viewer" },
  {
    label: "Up/Download",
    location: "pet%20store/updownload",
    role: "Editor",
  },
  {
    label: "More",
    location: "",
    submenu: [
      { label: "Tasks", location: "pet%20store/tasks", role: "Manager" },
    ],
  },
];

function labels(items: MenuItem[]): string[] {
  return items.map((item) => item.label);
}

describe("filterMenuForUser", () => {
  it("hides items with a role and drops submenus left empty", () => {
    expect(labels(filterMenuForUser(menu, false, []))).toEqual(["Tables"]);
  });

  it("shows everything to an admin", () => {
    expect(filterMenuForUser(menu, true, [])).toEqual(menu);
  });

  it("shows items for the roles the user has on the current schema", () => {
    expect(
      labels(filterMenuForUser(menu, false, ["Viewer", "Editor"]))
    ).toEqual(["Tables", "Schema", "Up/Download"]);
  });
});

let tableIds = ["Individuals", "VariantObservations"];

registerEndpoint("/vcfdemo/graphql", async (event) => {
  const { query } = await readBody(event);
  if (query.includes("_settings")) {
    return { data: { _settings: [] } };
  }
  return {
    data: { _schema: { tables: tableIds.map((id) => ({ id })) } },
  };
});

async function menuOf(role: string[], isAdmin = false) {
  const MenuItems = defineComponent({
    async setup() {
      const { userMenuItems } = await useLayoutMenu(
        ref("vcfdemo"),
        ref(isAdmin),
        ref(role)
      );
      return () =>
        h(
          "ul",
          userMenuItems.value.map((item) =>
            h("li", { "data-location": item.location }, item.label)
          )
        );
    },
  });
  clearNuxtData();
  const wrapper = await mountSuspended(MenuItems, { route: "/vcfdemo" });
  return wrapper.findAll("li");
}

describe("useLayoutMenu", () => {
  beforeEach(() => {
    tableIds = ["Individuals", "VariantObservations"];
  });

  it.each([["Count"], ["Aggregator"], ["Range"], ["Exists"]])(
    "offers Beacon to a user whose only role is %s, in a registry with Variant observations",
    async (role) => {
      const items = await menuOf([role]);

      expect(items.map((item) => item.text())).toEqual([
        "Tables",
        "Beacon",
        "GraphQL",
        "Help",
      ]);
      expect(
        items
          .find((item) => item.text() === "Beacon")!
          .attributes("data-location")
      ).toBe("/vcfdemo/beacon");
    }
  );

  it.each([["Count"], ["Aggregator"], ["Range"], ["Exists"], ["Viewer"]])(
    "does not offer Beacon to a user with the role %s in a registry without Variant observations",
    async (role) => {
      tableIds = ["Individuals"];

      const items = await menuOf([role]);

      expect(items.map((item) => item.text())).not.toContain("Beacon");
    }
  );

  it("does not offer Beacon to an admin in a registry without Variant observations", async () => {
    tableIds = ["Individuals"];

    const items = await menuOf([], true);

    expect(items.map((item) => item.text())).not.toContain("Beacon");
  });
});
