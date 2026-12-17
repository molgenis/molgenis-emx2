import type {
  ISchemaPermissions,
  ITablePermission,
  SchemaPermission,
} from "../../types/types";

const SESSION_PERMISSIONS_QUERY = `{_session { admin, roles, tablePermissions{ name, id, canView, canInsert, canUpdate, canDelete, isRowLevel } } }`;

const SCHEMA_ROLES_QUERY = `query {
  _schema {
    roles {
      name
      permissions {
        table
        isRowLevel
      }
    }
  }
}`;

export function emptySchemaPermissions(): ISchemaPermissions {
  return { admin: false, roles: [], tablePermissions: [], schemaRoles: [] };
}

/**
 * Fetches what the signed in user may do in a schema.
 * The roles of the schema itself are only fetched for users who can manage the schema.
 */
export async function fetchSchemaPermissions(
  schemaId: string
): Promise<ISchemaPermissions> {
  const response = await $fetch(`/${schemaId}/graphql`, {
    method: "POST",
    body: JSON.stringify({ query: SESSION_PERMISSIONS_QUERY }),
  });
  const sessionPermissions = response?.data?._session;
  const admin: boolean = sessionPermissions?.admin === true;
  const roles: string[] = sessionPermissions?.roles ?? [];
  const tablePermissions: ITablePermission[] =
    sessionPermissions?.tablePermissions ?? [];

  const schemaRoles = canManageSchema(admin, roles)
    ? await fetchSchemaRoles(schemaId)
    : [];

  return { admin, roles, tablePermissions, schemaRoles };
}

export async function fetchSchemaRoles(
  schemaId: string
): Promise<SchemaPermission[]> {
  const response = await $fetch(`/${schemaId}/graphql`, {
    method: "POST",
    body: JSON.stringify({ query: SCHEMA_ROLES_QUERY }),
  });
  return response?.data?._schema?.roles ?? [];
}

export function canManageSchema(admin: boolean, roles: string[]): boolean {
  return admin || roles.includes("Owner") || roles.includes("Manager");
}

export function findTablePermission(
  tablePermissions: ITablePermission[],
  tableId: string
): ITablePermission | undefined {
  return tablePermissions.find(
    (permission) => permission.id === tableId || permission.name === tableId
  );
}

/** The names of the schema roles that have row level permissions on any table. */
export function getRowLevelRoles(schemaRoles: SchemaPermission[]): string[] {
  return schemaRoles
    .filter((role) =>
      role.permissions.some((permission) => permission.isRowLevel)
    )
    .map((role) => role.name);
}

export function isTableRowLevel(
  schemaRoles: SchemaPermission[],
  tableId: string
): boolean {
  return schemaRoles.some((role) =>
    role.permissions.some(
      (permission) =>
        (permission.table === tableId || permission.table === "*") &&
        permission.isRowLevel
    )
  );
}
