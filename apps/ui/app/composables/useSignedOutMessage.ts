import { showError, useRoute, useState } from "nuxt/app";
import { computed, watch } from "vue";
import type { ISession } from "../../../tailwind-components/types/types";
import { isSignedInSession } from "../../../tailwind-components/app/utils/session";
import {
  createPageUnavailableError,
  isProtectedRoute,
} from "../util/pageAccess";

/** Replaces a protected page by a message as soon as the user signs out on it. */
export function useSignedOutMessage() {
  const route = useRoute();
  const session = useState<ISession | null>("session", () => null);
  const isSignedIn = computed(() => isSignedInSession(session.value));

  watch(isSignedIn, (signedIn) => {
    if (!signedIn && isProtectedRoute(route)) {
      showError(
        createPageUnavailableError(
          "You are signed out. Sign in with an authorized account to view this page."
        )
      );
    }
  });
}
