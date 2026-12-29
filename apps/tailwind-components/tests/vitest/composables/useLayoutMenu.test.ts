import { describe, expect, it, vi } from "vitest";
import { ref } from "vue";
import {
  filterMenuForUser,
  useLayoutMenu,
} from "../../../app/composables/useLayoutMenu";
import type { MenuItem } from "../../../types/types";

vi.mock("../../../app/composables/useMenu", () => ({
  useMenu: async () => ({ menu: ref([]), mobileMenu: ref([]) }),
}));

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

describe("the default schema menu", () => {
  it("offers Dashboard to every role, right after Tables", async () => {
    const { menuItems, userMenuItems } = await useLayoutMenu(
      ref("pet store"),
      ref(false),
      ref([])
    );
    expect(menuItems.value.slice(0, 2)).toEqual([
      { label: "Tables", location: "/pet store" },
      { label: "Dashboard", location: "/pet store/dashboard" },
    ]);
    expect(labels(userMenuItems.value)).toContain("Dashboard");
  });
});
