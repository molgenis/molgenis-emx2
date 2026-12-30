import { describe, expect, it } from "vitest";
import {
  filterMembers,
  findReplacedRole,
  getAssignableRoles,
  getUnmanageableMembersError,
  hasRole,
  toMemberRow,
} from "../../app/util/memberUtils";

const viewer = toMemberRow({ email: "ann@example.org", role: "Viewer" });
const annCustom = toMemberRow({ email: "ann@example.org", role: "Nurse" });
const manager = toMemberRow({ email: "bob", role: "Manager" });
const members = [viewer, annCustom, manager];

describe("toMemberRow", () => {
  it("identifies the row by user and role, a user can have two roles", () => {
    expect(viewer._rowIdString).not.toBe(annCustom._rowIdString);
    expect(viewer._rowId).toEqual({ email: "ann@example.org", role: "Viewer" });
  });
});

describe("filterMembers", () => {
  it.each([undefined, "", " "])("returns everything for '%s'", (search) => {
    expect(filterMembers(members, search)).toEqual(members);
  });

  it("matches on user and role, ignoring case", () => {
    expect(filterMembers(members, "BOB")).toEqual([manager]);
    expect(filterMembers(members, "nurse")).toEqual([annCustom]);
  });
});

describe("findReplacedRole", () => {
  it.each([
    ["Editor", "Viewer"],
    ["Doctor", "Nurse"],
    ["Viewer", undefined],
  ])("assigning %s replaces %s", (role, replaced) => {
    expect(findReplacedRole(members, { email: "ann@example.org", role })).toBe(
      replaced
    );
  });

  it("ignores the roles of other users and roles of the other kind", () => {
    expect(findReplacedRole(members, { email: "eve", role: "Editor" })).toBe(
      undefined
    );
    expect(findReplacedRole(members, { email: "bob", role: "Nurse" })).toBe(
      undefined
    );
  });
});

describe("hasRole", () => {
  it("compares both user and role", () => {
    expect(hasRole(members, { email: "bob", role: "Manager" })).toBe(true);
    expect(hasRole(members, { email: "bob", role: "Viewer" })).toBe(false);
  });
});

describe("getAssignableRoles", () => {
  const roles = ["Viewer", "Editor", "Manager", "Owner", "Nurse"];

  it.each([
    ["admin", true, [], roles],
    [
      "owner",
      false,
      ["Manager", "Owner"],
      ["Viewer", "Editor", "Manager", "Nurse"],
    ],
    ["manager", false, ["Manager"], ["Viewer", "Editor"]],
  ])("limits the roles for %s", (_user, isAdmin, userRoles, expected) => {
    expect(getAssignableRoles(roles, isAdmin, userRoles)).toEqual(expected);
  });
});

describe("getUnmanageableMembersError", () => {
  it("accepts members with an assignable role", () => {
    expect(getUnmanageableMembersError([viewer], ["Viewer"])).toBe("");
  });

  it("names the roles that are out of reach", () => {
    expect(getUnmanageableMembersError(members, ["Viewer"])).toContain(
      "'Nurse', 'Manager'"
    );
  });
});
