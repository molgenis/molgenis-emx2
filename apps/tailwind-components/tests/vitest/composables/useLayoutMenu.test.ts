import { describe, expect, it } from "vitest";
import { filterMenuForUser } from "../../../app/composables/useLayoutMenu";
import type { ISession, MenuItem } from "../../../types/types";

const SCHEMA = "pet store";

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
    expect(labels(filterMenuForUser(menu, null, SCHEMA))).toEqual(["Tables"]);
  });

  it("shows everything to an admin", () => {
    const session: ISession = { email: "admin", admin: true };

    expect(filterMenuForUser(menu, session, SCHEMA)).toEqual(menu);
  });

  it("shows items for the roles the user has on the current schema", () => {
    const session: ISession = {
      email: "editor",
      admin: false,
      roles: { [SCHEMA]: ["Viewer", "Editor"] },
    };

    expect(labels(filterMenuForUser(menu, session, SCHEMA))).toEqual([
      "Tables",
      "Schema",
      "Up/Download",
    ]);
  });

  it("ignores roles the user has on another schema", () => {
    const session: ISession = {
      email: "manager",
      admin: false,
      roles: { "other schema": ["Viewer", "Editor", "Manager"] },
    };

    expect(labels(filterMenuForUser(menu, session, SCHEMA))).toEqual([
      "Tables",
    ]);
  });
});
