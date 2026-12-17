import { useAsyncData, useState } from "nuxt/app";
import { computed, toValue, type MaybeRefOrGetter } from "vue";
import type { ISession, ITablePermission } from "../../types/types";
import {
  canManageSchema,
  emptySchemaPermissions,
  fetchSchemaPermissions,
  findTablePermission,
  getRowLevelRoles,
  isTableRowLevel,
} from "../utils/schemaPermissions";

/**
 * Loads what the signed in user may do in a schema, and keeps it up to date
 * when the schema changes or another user signs in.
 *
 * Components that ask for the same schema share one request and one result.
 * Without a schema, for example on the list of databases, it provides no permissions.
 */
export async function useSchemaPermissions(
  schemaId: MaybeRefOrGetter<string | undefined>
) {
  // read before any await, so that useAsyncData still has the component context
  const session = useState<ISession | null>("session", () => null);

  const { data, error, pending, refresh } = await useAsyncData(
    () => `schema-permissions:${toValue(schemaId) ?? ""}`,
    () => {
      const id = toValue(schemaId);
      return id
        ? fetchSchemaPermissions(id)
        : Promise.resolve(emptySchemaPermissions());
    },
    {
      default: emptySchemaPermissions,
      dedupe: "defer",
      watch: [() => session.value?.email],
    }
  );

  const roles = computed<string[]>(() => data.value.roles);
  const tablePermissions = computed<ITablePermission[]>(
    () => data.value.tablePermissions
  );
  const rowLevelRoles = computed<string[]>(() =>
    getRowLevelRoles(data.value.schemaRoles)
  );
  const canManage = computed<boolean>(() =>
    canManageSchema(data.value.admin, data.value.roles)
  );

  function hasRole(role: string): boolean {
    return roles.value.includes(role);
  }

  function getTablePermission(tableId: string): ITablePermission | undefined {
    return findTablePermission(tablePermissions.value, tableId);
  }

  function showRolesForTable(tableId: string): boolean {
    return canManage.value && isTableRowLevel(data.value.schemaRoles, tableId);
  }

  return {
    roles,
    tablePermissions,
    rowLevelRoles,
    canManage,
    hasRole,
    getTablePermission,
    showRolesForTable,
    pending,
    error,
    refresh,
  };
}

export type SchemaPermissions = Awaited<
  ReturnType<typeof useSchemaPermissions>
>;
