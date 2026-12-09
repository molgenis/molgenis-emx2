export const SIGN_IN_REQUIRED_STATE = "catalogueSignInRequired";

const ANONYMOUS_USER = "anonymous";

export function isSignedIn(email: string | null | undefined): boolean {
  return !!email && email !== ANONYMOUS_USER;
}

/** The backend sends the user back to `returnTo` after the identity provider signed them in. */
export function oidcSignInUrl(returnTo: string): string {
  return `/oidc-login?redirect=${encodeURIComponent(returnTo)}`;
}
