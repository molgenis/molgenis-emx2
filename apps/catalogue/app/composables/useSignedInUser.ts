import { computed } from "vue";
import { useSession } from "../../../tailwind-components/app/composables/useSession";

/**
 * The signed in user of the backend session. Only used in a private catalogue,
 * where pages are rendered in the browser, so the session cookie is sent.
 */
export async function useSignedInUser() {
  const { session, signOut } = await useSession();
  const email = computed(() => session.value?.email);
  const isSignedIn = computed(
    () => !!email.value && email.value !== "anonymous"
  );
  return { email, isSignedIn, signOut };
}
