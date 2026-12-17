import { useAsyncData, useRouter, useState } from "nuxt/app";
import { computed, type Ref } from "vue";
import type {
  ISession,
  ITablePermission,
  SchemaPermission,
} from "../../types/types";
import { openReAuthenticationWindow } from "../utils/openReAuthenticationWindow";
import {
  canManageSchema as canManage,
  fetchSchemaPermissions,
  fetchSchemaRoles,
  findTablePermission,
  getRowLevelRoles as getRowLevelRolesOf,
  isTableRowLevel as isRowLevelIn,
} from "../utils/schemaPermissions";

export const useSession = async () => {
  const router = useRouter();
  const session = useState<ISession | null>("session", () => null);
  const schemaPermissions = useState<Record<string, SchemaPermission[]>>(
    "schemaPermissions",
    () => ({})
  );
  let messageHandler: ((event: MessageEvent) => void) | null = null;

  const isAdmin = computed(() => session.value?.admin || false);

  if (!session.value) {
    await loadSession();
  }

  function hasRole(schemaId: string, role: string): boolean {
    return session.value?.roles?.[schemaId]?.includes(role) || false;
  }

  function canManageSchema(schemaId: string): boolean {
    return canManage(isAdmin.value, session.value?.roles?.[schemaId] ?? []);
  }

  function getTablePermissionsForSession(schemaId: string): ITablePermission[] {
    return session.value?.tablePermissions?.[schemaId] ?? [];
  }

  function getRowLevelRoles(schemaId: string): string[] {
    return getRowLevelRolesOf(schemaPermissions.value[schemaId] ?? []);
  }

  async function loadSchemaPermissions(schemaId: string): Promise<void> {
    if (canManageSchema(schemaId)) {
      const schemaRoles: SchemaPermission[] = await fetchSchemaRoles(schemaId);
      schemaPermissions.value = {
        ...schemaPermissions.value,
        [schemaId]: schemaRoles,
      };
    }
  }

  async function fetchSessionDetails() {
    return $fetch("/api/graphql", {
      method: "POST",
      body: JSON.stringify({
        query: `{_session { email, admin, token }}`,
      }),
    });
  }

  async function loadSession() {
    const sessionResult = await useAsyncData("session", () =>
      fetchSessionDetails()
    );

    if (sessionResult.error.value) {
      console.error("Error fetching session", sessionResult.error.value);
    }

    session.value = sessionResult.data.value?.data._session;
  }

  /**
   * Loads the roles and table permissions of the session for a schema, unless they are loaded already.
   * For users who can manage the schema, also loads the row level permissions of the schema's roles.
   */
  async function loadPermissionsForSchema(schemaId: string): Promise<void> {
    if (!session.value) {
      return;
    }
    if (
      session.value.roles?.[schemaId] !== undefined &&
      schemaPermissions.value[schemaId] !== undefined
    ) {
      return;
    }
    const permissions = await fetchSchemaPermissions(schemaId);
    if (!session.value) {
      return;
    }
    session.value.roles = {
      ...session.value.roles,
      [schemaId]: permissions.roles,
    };
    session.value.tablePermissions = {
      ...session.value.tablePermissions,
      [schemaId]: permissions.tablePermissions,
    };
    schemaPermissions.value = {
      ...schemaPermissions.value,
      [schemaId]: permissions.schemaRoles,
    };
  }

  async function reload(schemaId?: string) {
    session.value = null;
    schemaPermissions.value = {};

    const sessionResult = await fetchSessionDetails();

    if (!sessionResult) {
      console.error("Error reloading session");
    }

    session.value = sessionResult.data._session;

    if (schemaId) {
      await loadPermissionsForSchema(schemaId);
    }
  }

  async function hasSessionTimeout() {
    const { data, error } = await fetchSessionDetails();
    if (error) {
      console.error("Error testing session timeout", error);
      return false;
    }

    // compare the current frontend session user to the current backend session user
    return session.value?.email !== data._session.email;
  }

  function reAuthenticate(
    saveErrorMessage: Ref<string>,
    showReAuthenticateButton: Ref<boolean>,
    formMessage: Ref<string>
  ) {
    const url = router.resolve({
      name: "login",
      query: {
        reauthenticate: "true",
        redirect: encodeURIComponent(window.location.href),
      },
    });
    const reAuthWindow = openReAuthenticationWindow(window, url.href);

    messageHandler = (event) => {
      if (event.origin !== window.location.origin) {
        saveErrorMessage.value = "Error re-authenticating; Invalid origin";
        return;
      }
      if (event.data.status === "reAuthenticated") {
        saveErrorMessage.value = "";
        showReAuthenticateButton.value = false;
        formMessage.value =
          "Re-authenticated, please click 'save' to persist the form changes";
        if (reAuthWindow) {
          reAuthWindow.close();
        }
        if (messageHandler) {
          // remove after handling the message
          window.removeEventListener("message", messageHandler);
        }
      }
    };

    window.addEventListener("message", messageHandler);
    return messageHandler;
  }

  async function signOut(schemaId?: string) {
    const { data, error } = await $fetch("/api/graphql", {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
      },
      body: { query: `mutation { signout { status } }` },
    });

    if (error || data.signout.status !== "SUCCESS") {
      console.error("Error signing out:", error);
      return;
    }

    reload(schemaId);
  }

  function getTablePermissionForSession(
    schemaId: string,
    tableId: string
  ): ITablePermission | undefined {
    return findTablePermission(
      getTablePermissionsForSession(schemaId),
      tableId
    );
  }

  function isTableRowLevel(schemaId: string, tableId: string): boolean {
    return isRowLevelIn(schemaPermissions.value[schemaId] ?? [], tableId);
  }

  function showRolesForTable(schemaId: string, tableId: string): boolean {
    return canManageSchema(schemaId) && isTableRowLevel(schemaId, tableId);
  }

  return {
    isAdmin,
    session,

    getRowLevelRoles,
    getTablePermissionForSession,
    getTablePermissionsForSession,
    hasRole,
    loadPermissionsForSchema,
    loadSchemaPermissions,
    reload,
    hasSessionTimeout,
    reAuthenticate,
    signOut,
    showRolesForTable,
  };
};
