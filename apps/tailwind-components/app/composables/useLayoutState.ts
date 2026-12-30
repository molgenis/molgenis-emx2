import { computed, ref, watch } from "vue";
import { useRoute } from "#app/composables/router";
import { useSchemaPermissions } from "../composables/useSchemaPermissions";
import { useSession } from "../composables/useSession";
import { isSignedInSession } from "../utils/session";
import { useLogo, type LogoUrls } from "../composables/useLogo";
import { useLayoutHead } from "./useLayoutHead";
import { useLayoutMenu } from "./useLayoutMenu";

export async function useLayoutState() {
  const route = useRoute();
  const schema = computed(() => route.params.schema as string);
  const [{ session, isAdmin, signOut }, { roles }] = await Promise.all([
    useSession(),
    useSchemaPermissions(schema),
  ]);
  const logoUrls = ref<LogoUrls>({});

  watch(
    () => route.params.schema,
    async (currentSchema) => {
      logoUrls.value = await useLogo(currentSchema);
    },
    { immediate: true }
  );

  useLayoutHead(route);

  const isSignedIn = computed(() => isSignedInSession(session.value));
  const { menuItems, userMenuItems, mobileMenuItems } = await useLayoutMenu(
    schema,
    isAdmin,
    roles
  );

  return {
    isSignedIn,
    logoUrls,
    menuItems,
    mobileMenuItems,
    session,
    signOut,
    userMenuItems,
  };
}
