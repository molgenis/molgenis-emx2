import { withBasePath } from "../../../metadata-utils/src/basePath";

export function oidcLoginUrl(redirectAfterLogin: string): string {
  return withBasePath("/oidc-login") + `?redirect=${redirectAfterLogin}`;
}

export function afterReauthenticationUrl(): string {
  return withBasePath("/");
}
