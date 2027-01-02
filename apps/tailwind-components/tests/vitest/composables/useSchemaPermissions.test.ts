import { clearNuxtData, clearNuxtState, useState } from "nuxt/app";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { effectScope, nextTick, ref, type MaybeRefOrGetter } from "vue";
import { useSchemaPermissions as useSchemaPermissionsOutsideScope } from "../../../app/composables/useSchemaPermissions";
import type { ISession } from "../../../types/types";

const fetchMock = vi.fn();
vi.stubGlobal("$fetch", fetchMock);

const petPermission = {
  id: "Pet",
  name: "Pet",
  canView: true,
  canInsert: true,
  canUpdate: false,
  canDelete: false,
  isRowLevel: true,
};

function sessionResponse(roles: string[], admin = false) {
  return {
    data: { _session: { admin, roles, tablePermissions: [petPermission] } },
  };
}

function schemaRolesResponse() {
  return {
    data: {
      _schema: {
        roles: [
          {
            name: "DragonKeeper",
            permissions: [{ table: "Pet", isRowLevel: true }],
          },
          {
            name: "Viewer",
            permissions: [{ table: "Pet", isRowLevel: false }],
          },
        ],
      },
    },
  };
}

let scope = effectScope();

/** Runs the composable in a scope, like a component does, so its watchers stop after each test. */
function useSchemaPermissions(schemaId: MaybeRefOrGetter<string | undefined>) {
  return scope.run(() => useSchemaPermissionsOutsideScope(schemaId))!;
}

function signInAs(email: string) {
  useState<ISession | null>("session").value = { email, admin: false };
}

describe("useSchemaPermissions", () => {
  beforeEach(() => {
    vi.resetAllMocks();
    clearNuxtData();
    clearNuxtState();
    signInAs("user@test.com");
    scope = effectScope();
  });

  afterEach(() => {
    scope.stop();
  });

  it("should provide the roles and table permissions of the user in the schema", async () => {
    fetchMock.mockResolvedValueOnce(sessionResponse(["Editor"]));

    const permissions = await useSchemaPermissions("pet store");

    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(fetchMock).toHaveBeenCalledWith(
      "/pet store/graphql",
      expect.anything()
    );
    expect(permissions.roles.value).toEqual(["Editor"]);
    expect(permissions.hasRole("Editor")).toBe(true);
    expect(permissions.hasRole("Manager")).toBe(false);
    expect(permissions.getTablePermission("Pet")).toEqual(petPermission);
    expect(permissions.getTablePermission("Order")).toBeUndefined();
    expect(permissions.canManage.value).toBe(false);
  });

  it("should not fetch the schema roles for users who cannot manage the schema", async () => {
    fetchMock.mockResolvedValueOnce(sessionResponse(["Editor"]));

    const permissions = await useSchemaPermissions("pet store");

    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(permissions.rowLevelRoles.value).toEqual([]);
    expect(permissions.showRolesForTable("Pet")).toBe(false);
  });

  it("should provide the row level roles to managers of the schema", async () => {
    fetchMock
      .mockResolvedValueOnce(sessionResponse(["Manager"]))
      .mockResolvedValueOnce(schemaRolesResponse());

    const permissions = await useSchemaPermissions("pet store");

    expect(permissions.canManage.value).toBe(true);
    expect(permissions.rowLevelRoles.value).toEqual(["DragonKeeper"]);
    expect(permissions.showRolesForTable("Pet")).toBe(true);
    expect(permissions.showRolesForTable("Order")).toBe(false);
  });

  it("should let admins manage every schema", async () => {
    fetchMock
      .mockResolvedValueOnce(sessionResponse([], true))
      .mockResolvedValueOnce(schemaRolesResponse());

    const permissions = await useSchemaPermissions("pet store");

    expect(permissions.canManage.value).toBe(true);
    expect(permissions.rowLevelRoles.value).toEqual(["DragonKeeper"]);
  });

  it("should provide the admin flag and the names of the schema roles to those who manage", async () => {
    fetchMock
      .mockResolvedValueOnce(sessionResponse([], true))
      .mockResolvedValueOnce(schemaRolesResponse());

    const permissions = await useSchemaPermissions("pet store");

    expect(permissions.admin.value).toBe(true);
    expect(permissions.schemaRoleNames.value).toEqual([
      "DragonKeeper",
      "Viewer",
    ]);
  });

  it("should provide no role names and no admin flag to users who cannot manage", async () => {
    fetchMock.mockResolvedValueOnce(sessionResponse(["Editor"]));

    const permissions = await useSchemaPermissions("pet store");

    expect(permissions.admin.value).toBe(false);
    expect(permissions.schemaRoleNames.value).toEqual([]);
  });

  it("should provide no permissions without a schema", async () => {
    const permissions = await useSchemaPermissions(undefined);

    expect(fetchMock).not.toHaveBeenCalled();
    expect(permissions.roles.value).toEqual([]);
    expect(permissions.tablePermissions.value).toEqual([]);
  });

  it("should share one request between callers of the same schema", async () => {
    fetchMock.mockResolvedValueOnce(sessionResponse(["Editor"]));

    const [first, second] = await Promise.all([
      useSchemaPermissions("pet store"),
      useSchemaPermissions("pet store"),
    ]);

    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(second.roles.value).toEqual(first.roles.value);
  });

  it("should provide no permissions when the request fails", async () => {
    fetchMock.mockRejectedValueOnce(new Error("Network error"));

    const permissions = await useSchemaPermissions("pet store");

    expect(permissions.error.value).toBeTruthy();
    expect(permissions.roles.value).toEqual([]);
    expect(permissions.getTablePermission("Pet")).toBeUndefined();
    expect(permissions.canManage.value).toBe(false);
  });

  it("should load the permissions again when the schema changes", async () => {
    fetchMock
      .mockResolvedValueOnce(sessionResponse(["Editor"]))
      .mockResolvedValueOnce(sessionResponse(["Viewer"]));
    const schemaId = ref("pet store");

    const permissions = await useSchemaPermissions(schemaId);
    schemaId.value = "catalogue";
    await vi.waitFor(() => expect(permissions.roles.value).toEqual(["Viewer"]));

    expect(fetchMock).toHaveBeenLastCalledWith(
      "/catalogue/graphql",
      expect.anything()
    );
  });

  it("should load the permissions again when another user signs in", async () => {
    fetchMock
      .mockResolvedValueOnce(sessionResponse(["Viewer"]))
      .mockResolvedValueOnce(sessionResponse(["Editor"]));

    const permissions = await useSchemaPermissions("pet store");
    signInAs("other@test.com");
    await nextTick();
    await vi.waitFor(() => expect(permissions.roles.value).toEqual(["Editor"]));

    expect(fetchMock).toHaveBeenCalledTimes(2);
  });
});
