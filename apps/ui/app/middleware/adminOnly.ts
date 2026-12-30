import { abortNavigation, defineNuxtRouteMiddleware, navigateTo } from "#app";
import { useSession } from "../../../tailwind-components/app/composables/useSession";
import {
  createPageUnavailableError,
  hasActiveSession,
} from "../util/pageAccess";

export default defineNuxtRouteMiddleware(async () => {
  const { isAdmin } = await useSession();
  if (!isAdmin.value) {
    return (await hasActiveSession())
      ? abortNavigation(
          createPageUnavailableError(
            "You are not authorized to view this page. Only administrators have access."
          )
        )
      : navigateTo("/login");
  }
});
