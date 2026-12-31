import { $fetch } from "ofetch";
import type { MemberRow, MemberRole } from "../interfaces/interfaces";
import { isSystemRole, schemaGraphqlUrl } from "./adminUtils";

export async function getMembers(
  schemaId: string
): Promise<{ members: MemberRow[]; assignableRoles: string[] }> {
  const response = await $fetch<{
    data: {
      _session: { admin: boolean; roles: string[] | null };
      _schema: { members: MemberRole[]; roles: { name: string }[] };
    };
  }>(schemaGraphqlUrl(schemaId), {
    method: "POST",
    body: {
      query: "{_session{admin,roles},_schema{members{email,role},roles{name}}}",
    },
  });
  const { _session, _schema } = response.data;
  return {
    members: _schema.members.map(toMemberRow),
    assignableRoles: getAssignableRoles(
      _schema.roles.map(({ name }) => name),
      _session.admin,
      _session.roles ?? []
    ),
  };
}

export async function addMember(schemaId: string, { email, role }: MemberRole) {
  await $fetch(schemaGraphqlUrl(schemaId), {
    method: "POST",
    body: {
      query: `mutation change($members:[MolgenisMembersInput]){change(members:$members){message}}`,
      variables: { members: [{ email, role }] },
    },
  });
}

export async function removeMembers(schemaId: string, members: MemberRole[]) {
  await $fetch(schemaGraphqlUrl(schemaId), {
    method: "POST",
    body: {
      query: `mutation drop($memberRoles:[MolgenisMembersInput]){drop(memberRoles:$memberRoles){message}}`,
      variables: {
        memberRoles: members.map(({ email, role }) => ({ email, role })),
      },
    },
  });
}

/**
 * The backend replaces a role by a new one of the same kind (system or custom), so the
 * current role only has to be removed when the kind changes.
 */
export async function changeMemberRole(
  schemaId: string,
  current: MemberRole,
  role: string
) {
  await addMember(schemaId, { email: current.email, role });
  if (!isSameKindOfRole(current.role, role)) {
    await removeMembers(schemaId, [current]);
  }
}

/**
 * Follows the grants in the database: a manager can assign the roles up to Editor, an owner
 * also Manager and the custom roles, and only an admin can assign Owner.
 */
export function getAssignableRoles(
  roleNames: string[],
  isAdmin: boolean,
  userRoles: string[]
): string[] {
  if (isAdmin) return roleNames;
  if (userRoles.includes("Owner")) {
    return roleNames.filter((role) => role !== "Owner");
  }
  return roleNames.filter(
    (role) => isSystemRole(role) && role !== "Owner" && role !== "Manager"
  );
}

/** Empty when the user can change and remove these members. */
export function getUnmanageableMembersError(
  members: MemberRole[],
  assignableRoles: string[]
): string {
  const roles = new Set(
    members
      .map(({ role }) => role)
      .filter((role) => !assignableRoles.includes(role))
  );
  return roles.size
    ? `You do not have permission to change or remove members with the role ${Array.from(
        roles
      )
        .map((role) => `'${role}'`)
        .join(", ")}. Ask a schema owner or an administrator to do this.`
    : "";
}

/** The other role that the backend takes away when this role is assigned. */
export function findReplacedRole(
  members: MemberRole[],
  { email, role }: MemberRole
): string | undefined {
  return members.find(
    (member) =>
      member.email === email &&
      member.role !== role &&
      isSameKindOfRole(member.role, role)
  )?.role;
}

export function hasRole(
  members: MemberRole[],
  { email, role }: MemberRole
): boolean {
  return members.some(
    (member) => member.email === email && member.role === role
  );
}

export function toMemberRow({ email, role }: MemberRole): MemberRow {
  return {
    email,
    role,
    _rowId: { email, role },
    _rowIdString: `${email}/${role}`,
  };
}

export function filterMembers(members: MemberRow[], search = ""): MemberRow[] {
  const term = search.trim().toLowerCase();
  return members.filter(({ email, role }) =>
    [email, role].some((text) => text.toLowerCase().includes(term))
  );
}

function isSameKindOfRole(a: string, b: string): boolean {
  return isSystemRole(a) === isSystemRole(b);
}
