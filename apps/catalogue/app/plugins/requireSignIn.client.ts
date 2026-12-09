import { defineNuxtPlugin, useRuntimeConfig, useState } from "#app";
import { useSettings } from "../../../tailwind-components/app/composables/useSettings";
import {
  isSignedIn,
  oidcSignInUrl,
  SIGN_IN_REQUIRED_STATE,
} from "../utils/signIn";

interface ISessionResponse {
  data?: { _session?: { email?: string } };
}

/**
 * The single page app only shows data to signed in users. It checks the session
 * before app.vue runs, so an anonymous visitor makes no requests for schema data.
 * This is not what protects the data: the schema permissions do that.
 */
export default defineNuxtPlugin(async (nuxtApp) => {
  const isSignInRequired = useState<boolean>(
    SIGN_IN_REQUIRED_STATE,
    () => false
  );
  if (!useRuntimeConfig().public.spa) {
    return;
  }

  const response = await $fetch<ISessionResponse>("/api/graphql", {
    method: "POST",
    body: { query: "{_session{email}}" },
  });
  if (isSignedIn(response.data?._session?.email)) {
    return;
  }

  const settings = await nuxtApp.runWithContext(() => useSettings());
  if (settings.value?.isOidcEnabled) {
    window.location.assign(oidcSignInUrl(window.location.href));
  }
  isSignInRequired.value = true;
});
