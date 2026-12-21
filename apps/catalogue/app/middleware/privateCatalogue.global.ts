import { defineNuxtRouteMiddleware, navigateTo, useRuntimeConfig } from "#app";
import { useSignedInUser } from "../composables/useSignedInUser";

const PUBLIC_PATHS = ["/welcome", "/login"];

/**
 * In a private catalogue (NUXT_PUBLIC_PRIVATE_CATALOGUE=true) visitors who are
 * not signed in only see the welcome and sign in pages; every other page sends
 * them to the welcome page, which brings them back here after signing in.
 */
export default defineNuxtRouteMiddleware(async (to) => {
  if (!useRuntimeConfig().public.privateCatalogue) return;
  if (PUBLIC_PATHS.includes(to.path)) return;
  const { isSignedIn } = await useSignedInUser();
  if (!isSignedIn.value) {
    const query = to.fullPath === "/" ? {} : { redirectTo: to.fullPath };
    return navigateTo({ path: "/welcome", query }, { replace: true });
  }
});
