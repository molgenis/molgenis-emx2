import type { ISetting } from "../../../metadata-utils/src";
import type { TableRow } from "../../../metadata-utils/src/types";
import type { TablePermission } from "../../../tailwind-components/types/types";

export type User = {
  email: string;
  enabled: boolean;
  roles?: string[];
  tokens?: string[];
} & TableRow;

export interface BackendUser {
  email: string;
  settings: ISetting[];
  enabled: boolean;
  roles?: Role[];
}

export interface SchemaInfo {
  id: string;
  label: string;
}

export interface Role {
  schemaId: string;
  role: string;
}

export interface UpdateUser {
  email: string;
  enabled?: boolean;
  password?: string;
  roles?: Role[];
  revokedRoles: Role[];
}

type abstractRole = { schemaId: string; role: string; users: string[] };

export type BackendCustomRole = abstractRole & {
  permissions: TablePermission[];
};

export type CustomRole = abstractRole & TableRow & { tables: string[] };

export type NewCustomRole = abstractRole & { permissions: TablePermission[] };

export type RoleModalMode = "create" | "edit" | "copy";

export type CustomRoleUpdate = {
  schemaId: string;
  role: string;
  permissions: TablePermission[];
  addedUsers: string[];
  removedUsers: string[];
};

export interface NewDatabase {
  name: string;
  description: string;
  template: string | null;
  includeDemoData: boolean;
}

export interface CreatedDatabase {
  name: string;
  taskId?: string | null;
}

export type SettingsRow = ISetting & TableRow;

export type SettingModalMode = "create" | "edit" | "view";

export interface MemberRole {
  email: string;
  role: string;
}

/** One role of a user in a schema. A user has at most one system and one custom role per schema. */
export type MemberRow = MemberRole & TableRow;
