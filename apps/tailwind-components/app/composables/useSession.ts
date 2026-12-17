import { useAsyncData, useRouter, useState } from "nuxt/app";
import { computed, type Ref } from "vue";
import type { ISession } from "../../types/types";
import { openReAuthenticationWindow } from "../utils/openReAuthenticationWindow";

/**
 * The signed in user. For what the user may do in a schema, use useSchemaPermissions.
 */
export const useSession = async () => {
  const router = useRouter();
  const session = useState<ISession | null>("session", () => null);
  let messageHandler: ((event: MessageEvent) => void) | null = null;

  const isAdmin = computed(() => session.value?.admin || false);

  if (!session.value) {
    await loadSession();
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

  async function reload() {
    session.value = null;

    const sessionResult = await fetchSessionDetails();

    if (!sessionResult) {
      console.error("Error reloading session");
    }

    session.value = sessionResult.data._session;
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

  return {
    isAdmin,
    session,

    reload,
    hasSessionTimeout,
    reAuthenticate,
    signOut,
  };
};
