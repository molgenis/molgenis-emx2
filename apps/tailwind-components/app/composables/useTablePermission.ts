import { computed } from "vue";
import type { TableType } from "../../../metadata-utils/src/types";
import type { ITablePermission } from "../../types/types";
import { findTablePermission } from "../utils/schemaPermissions";
import type { SchemaPermissions } from "./useSchemaPermissions";

/**
 * Derives the table level and row level permissions for a single table from
 * the permissions of the schema. Ontology tables are always viewable.
 */
export function useTablePermission(
  schemaPermissions: Pick<SchemaPermissions, "roles" | "tablePermissions">,
  tableId: string,
  tableType?: TableType
) {
  const permission = computed<ITablePermission | undefined>(() =>
    findTablePermission(schemaPermissions.tablePermissions.value, tableId)
  );

  const canView = computed(
    () => permission.value?.canView || tableType === "ONTOLOGIES" || false
  );
  const canInsert = computed(() => permission.value?.canInsert || false);
  const canUpdate = computed(() => permission.value?.canUpdate || false);
  const canDelete = computed(() => permission.value?.canDelete || false);
  const canEdit = computed(
    () => canInsert.value || canUpdate.value || canDelete.value
  );
  const isRowLevel = computed(() => permission.value?.isRowLevel || false);
  const userRoles = computed(() => schemaPermissions.roles.value);

  return {
    permission,
    canView,
    canInsert,
    canUpdate,
    canDelete,
    canEdit,
    isRowLevel,
    userRoles,
  };
}
