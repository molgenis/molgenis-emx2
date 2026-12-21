import { describe, expect, it } from "vitest";
import { computed } from "vue";
import { useTablePermission } from "../../../app/composables/useTablePermission";
import type { ITablePermission } from "../../../types/types";

function permissionsWith(
  permissions: Partial<ITablePermission>[],
  roles: string[] = []
) {
  return {
    roles: computed(() => roles),
    tablePermissions: computed(() => permissions as ITablePermission[]),
  };
}

describe("useTablePermission", () => {
  it("should expose the permissions of the requested table", () => {
    const permissions = permissionsWith([
      { id: "Pet", name: "Pet", canView: true, canInsert: true },
      { id: "Order", name: "Order", canView: true, canDelete: true },
    ]);

    const pet = useTablePermission(permissions, "Pet");

    expect(pet.canView.value).toBe(true);
    expect(pet.canInsert.value).toBe(true);
    expect(pet.canUpdate.value).toBe(false);
    expect(pet.canDelete.value).toBe(false);
    expect(pet.canEdit.value).toBe(true);
  });

  it("should deny everything for a table without permissions", () => {
    const permissions = permissionsWith([
      { id: "Pet", name: "Pet", canView: true },
    ]);

    const order = useTablePermission(permissions, "Order");

    expect(order.canView.value).toBe(false);
    expect(order.canInsert.value).toBe(false);
    expect(order.canUpdate.value).toBe(false);
    expect(order.canDelete.value).toBe(false);
    expect(order.canEdit.value).toBe(false);
  });

  it("should always allow viewing ontology tables", () => {
    const permissions = permissionsWith([]);

    const tag = useTablePermission(permissions, "Tag", "ONTOLOGIES");

    expect(tag.canView.value).toBe(true);
    expect(tag.canEdit.value).toBe(false);
  });

  it("should report row level security and the roles of the user", () => {
    const permissions = permissionsWith(
      [{ id: "Pet", name: "Pet", canView: true, isRowLevel: true }],
      ["group a"]
    );

    const pet = useTablePermission(permissions, "Pet");

    expect(pet.isRowLevel.value).toBe(true);
    expect(pet.userRoles.value).toEqual(["group a"]);
  });
});
