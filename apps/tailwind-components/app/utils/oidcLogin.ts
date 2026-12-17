import type { LocationQueryValue } from "vue-router";
import { sanitizeRedirectPath } from "./redirect";

/**
 * The backend url that starts an OIDC sign in and, once signed in, sends the
 * user to `redirectTo`. Only a path on this host is passed on, as the backend
 * redirects to it without checking it; anything else becomes `/`.
 *
 * Uses `/_login` rather than `/oidc-login`: reverse proxies in front of an SSR
 * app (see apps/catalogue/sample-nginx.conf) only send `/_login` and
 * `/_callback` to the backend.
 */
export function oidcLoginUrl(
  redirectTo: LocationQueryValue | LocationQueryValue[] | undefined
): string {
  let path = "/";
  try {
    path = sanitizeRedirectPath(redirectTo ?? "/");
  } catch {
    path = "/";
  }
  return `/_login?redirect=${encodeURIComponent(path)}`;
}
