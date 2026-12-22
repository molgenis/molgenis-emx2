import { describe, expect, it } from "vitest";
import { filterMenuForUser } from "../../../app/composables/useLayoutMenu";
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
