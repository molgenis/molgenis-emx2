import { createError } from "nuxt/app";
import type { RouteLocationNormalized } from "vue-router";
import { useSession } from "../../../tailwind-components/app/composables/useSession";
import { isSignedInSession } from "../../../tailwind-components/app/utils/session";

const PROTECTING_MIDDLEWARE = ["admin-only", "manager-only"];

export function isProtectedRoute(
  route: Pick<RouteLocationNormalized, "matched">
): boolean {
  return route.matched.some(({ meta }) =>
    [meta.middleware]
      .flat()
      .some(
        (middleware) =>
          typeof middleware === "string" &&
          PROTECTING_MIDDLEWARE.includes(middleware)
      )
  );
}

/**
 * Signing in only helps a user without a session. Sending a signed-in user to the login
 * page would loop with OIDC, which returns to the same page right away.
 */
export async function hasActiveSession(): Promise<boolean> {
  const { session, hasSessionTimeout } = await useSession();
  return isSignedInSession(session.value) && !(await hasSessionTimeout());
}

export function createPageUnavailableError(message: string) {
  return createError({
    status: 403,
    statusText: "Forbidden",
    message,
    fatal: true,
  });
}
