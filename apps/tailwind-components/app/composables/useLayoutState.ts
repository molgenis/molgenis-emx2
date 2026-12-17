import { computed, ref, watch } from "vue";
import { useRoute } from "#app/composables/router";
import { useSchemaPermissions } from "../composables/useSchemaPermissions";
import { useSession } from "../composables/useSession";
import { useLogo } from "../composables/useLogo";
import { useLayoutHead } from "./useLayoutHead";
import { useLayoutMenu } from "./useLayoutMenu";

export async function useLayoutState() {
  const route = useRoute();
  const schema = computed(() => route.params.schema as string);
  // start both before awaiting, so that useAsyncData still has the component context
  const [{ session, isAdmin, signOut }, { roles }] = await Promise.all([
    useSession(),
    useSchemaPermissions(schema),
  ]);
  const logoUrl = ref<string | undefined>(undefined);

  watch(
    () => route.params.schema,
    async (currentSchema) => {
      logoUrl.value = await useLogo(currentSchema);
    },
    { immediate: true }
  );

  useLayoutHead(route);

  const isSignedIn = computed(
    () => !!session.value?.email && session.value?.email !== "anonymous"
  );
  const { menuItems, userMenuItems, mobileMenuItems } = await useLayoutMenu(
    schema,
    isAdmin,
    roles
  );

  return {
    isSignedIn,
    logoUrl,
    menuItems,
    mobileMenuItems,
    session,
    signOut: () => signOut(schema.value),
    userMenuItems,
  };
}
