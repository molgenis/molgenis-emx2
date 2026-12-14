import { useAsyncData, useRouter, useState } from "nuxt/app";
import { computed, ref, type Ref } from "vue";
import type {
  ISession,
  ITablePermission,
  SchemaPermission,
  TablePermission,
} from "../../types/types";
import { openReAuthenticationWindow } from "../utils/openReAuthenticationWindow";

export const useSession = async (schemaId?: string) => {
  const router = useRouter();
  const session = useState<ISession | null>("session", () => null);
  const schemaPermissions = useState<SchemaPermission[]>(
    "schemaPermissions",
    () => []
  );
  let messageHandler: ((event: MessageEvent) => void) | null = null;

  const isAdmin = computed(() => session.value?.admin || false);
  const isOwner = computed(() => hasRole("Owner"));
  const isManager = computed(() => hasRole("Manager"));

  if (
    !session.value ||
    (schemaId && session.value.roles?.[schemaId] === undefined)
  ) {
    await loadSession().then(loadSchemaPermissions);
  }

  const tablePermissionsForSession = computed<ITablePermission[]>(() =>
    schemaId ? session.value?.tablePermissions?.[schemaId] ?? [] : []
  );

  const rowLevelRoles = computed<string[]>(() =>
    getRolesForSchema(schemaPermissions.value)
  );

  function hasRole(role: string): boolean {
    if (schemaId) {
      return session.value?.roles?.[schemaId]?.includes(role) || false;
    } else {
      return false;
    }
  }

  async function loadSchemaPermissions(): Promise<void> {
    if (schemaId && (isAdmin.value || isOwner.value || isManager.value)) {
      const response = await $fetch(`/${schemaId}/graphql`, {
        method: "POST",
        body: JSON.stringify({
          query: `query {
                    _schema {
                      roles {
                        name
                        permissions {
                          table
                          isRowLevel
                        }
                      }
                    }
                  }`,
        }),
      });
      const schemaRoles: SchemaPermission[] =
        response?.data?._schema?.roles || [];
      schemaPermissions.value = schemaRoles;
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

  async function fetchPermissions(schemaId: string) {
    return $fetch(`/${schemaId}/graphql`, {
      method: "POST",
      body: JSON.stringify({
        query: `{_session { roles, tablePermissions{ name, id, canView, canInsert, canUpdate, canDelete, isRowLevel } } }`,
      }),
    });
  }

  async function loadSession() {
    const permissionsPromise = schemaId
      ? useAsyncData("permissions_" + schemaId, () =>
          fetchPermissions(schemaId)
        )
      : Promise.resolve(null);

    const sessionPromise = useAsyncData("session", () => fetchSessionDetails());

    // parallel requests
    const [permissionsResult, sessionResult] = await Promise.all([
      permissionsPromise,
      sessionPromise,
    ]);

    if (sessionResult.error.value || permissionsResult?.error.value) {
      console.error("Error fetching session", sessionResult.error.value);
    }

    session.value = sessionResult.data.value?.data._session;

    if (session.value && schemaId && permissionsResult) {
      session.value.roles = {};
      session.value.tablePermissions = {};

      session.value.roles[schemaId] =
        permissionsResult?.data.value?.data?._session?.roles;
      session.value.tablePermissions[schemaId] =
        permissionsResult?.data.value?.data?._session?.tablePermissions;
    }
  }

  /**
   * Loads the roles and table permissions for a schema the session has none for yet,
   * for example after client-side navigation to another schema.
   */
  async function loadPermissionsForSchema(
    otherSchemaId: string
  ): Promise<void> {
    if (!session.value || session.value.roles?.[otherSchemaId] !== undefined) {
      return;
    }
    const permissionsResult = await fetchPermissions(otherSchemaId);
    if (!session.value) {
      return;
    }
    session.value.roles = {
      ...session.value.roles,
      [otherSchemaId]: permissionsResult?.data?._session?.roles ?? [],
    };
    session.value.tablePermissions = {
      ...session.value.tablePermissions,
      [otherSchemaId]:
        permissionsResult?.data?._session?.tablePermissions ?? [],
    };
  }

  async function reload() {
    session.value = null;

    // parallel requests
    const [permissionsResult, sessionResult] = await Promise.all([
      schemaId ? fetchPermissions(schemaId) : Promise.resolve(null),
      fetchSessionDetails(),
    ]);

    if (!sessionResult) {
      console.error("Error reloading session");
    }

    session.value = sessionResult.data._session;

    if (session.value && schemaId && permissionsResult) {
      session.value.roles = {};
      session.value.tablePermissions = {};

      session.value.roles[schemaId] = permissionsResult.data?._session?.roles;
      session.value.tablePermissions[schemaId] =
        permissionsResult.data?._session?.tablePermissions;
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

  async function signOut() {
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

    reload();
  }

  function getTablePermissionForSession(
    tableId: string
  ): ITablePermission | undefined {
    return tablePermissionsForSession.value.find(
      (permission) => permission.id === tableId || permission.name === tableId
    );
  }

  function isTableRowLevel(tableId: string): boolean {
    return schemaPermissions.value.some((schemaPermission) =>
      schemaPermission.permissions.some(
        (permission) =>
          (permission.table === tableId || permission.table === "*") &&
          permission.isRowLevel
      )
    );
  }

  function showRolesForTable(tableId: string): boolean {
    return (
      (isAdmin.value || isOwner.value || isManager.value) &&
      isTableRowLevel(tableId)
    );
  }

  return {
    isAdmin,
    rowLevelRoles,
    session,
    tablePermissionsForSession,

    getTablePermissionForSession,
    loadPermissionsForSchema,
    loadSchemaPermissions,
    reload,
    hasSessionTimeout,
    reAuthenticate,
    signOut,
    showRolesForTable,
  };
};

function getRolesForSchema(roles: SchemaPermission[]): string[] {
  return (
    roles
      .filter((role: SchemaPermission) =>
        role.permissions.some(
          (permission: TablePermission) => permission.isRowLevel
        )
      )
      .map((role: SchemaPermission) => role.name) || []
  );
}
