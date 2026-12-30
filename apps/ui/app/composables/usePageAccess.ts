import { createError, showError, type NuxtError } from "nuxt/app";
import { computed, toValue, watch, type MaybeRefOrGetter } from "vue";

const NO_ACCESS_STATUSES = [403, 404];

/**
 * Replaces the page by the general error page when the user has no access to it, also when
 * access is lost while the page is open, for example by signing out.
 */
export function usePageAccess(
  hasAccess: MaybeRefOrGetter<boolean>,
  permissionError?: MaybeRefOrGetter<NuxtError | undefined>
) {
  const pageError = computed(() =>
    toValue(hasAccess) ? undefined : toPageError(toValue(permissionError))
  );

  if (pageError.value) {
    throw pageError.value;
  }

  watch(pageError, (error) => {
    if (error) {
      showError(error);
    }
  });
}

/** The backend answers 404 for a schema that the user is not allowed to see. */
function toPageError(permissionError?: NuxtError) {
  const status = permissionError?.status;
  return status && !NO_ACCESS_STATUSES.includes(status)
    ? createError({
        status,
        message: "Your permissions for this page could not be loaded.",
        fatal: true,
      })
    : createError({ status: 404, fatal: true });
}
