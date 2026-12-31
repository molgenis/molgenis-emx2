<script setup lang="ts">
import { definePageMeta, navigateTo, useRouter } from "#imports";
import Container from "../../../tailwind-components/app/components/Container.vue";
import SignInForm from "../../../tailwind-components/app/components/SignInForm.vue";
import { useSession } from "../../../tailwind-components/app/composables/useSession";
import { useSettings } from "../../../tailwind-components/app/composables/useSettings";
import { oidcLoginUrl } from "../../../tailwind-components/app/utils/oidcLogin";
import { storeCatalogueState } from "../composables/catalogueStorage";
import { useCatalogueFilters } from "../composables/useCatalogueFilters";
import { useSelection } from "../composables/useSelection";

definePageMeta({
  layout: "lifelines",
  middleware: [
    /** With OIDC the backend handles the sign in, and then sends the user back to the catalogue */
    async function () {
      const router = useRouter();
      const selection = useSelection();
      const { filters, hiddenAssessmentIds } = useCatalogueFilters();
      const settings = await useSettings();
      if (settings.value?.isOidcEnabled) {
        storeCatalogueState({
          selection: selection.value,
          filters: filters.value,
          hiddenAssessmentIds: hiddenAssessmentIds.value,
        });
        const { href } = router.resolve("/shop/catalogue");
        return navigateTo(oidcLoginUrl(window.location.pathname + href), {
          external: true,
          replace: true,
        });
      }
    },
  ],
});

const { reload } = await useSession();

async function onSignedIn() {
  await reload();
  await navigateTo("/shop/catalogue", { replace: true });
}
</script>

<template>
  <Container wide class="py-7.5">
    <section
      class="w-full md:w-8/12 lg:w-6/12 xl:w-4/12 mx-auto p-5 rounded-t-base rounded-b-alt bg-content text-title-contrast shadow-primary"
      aria-labelledby="sign-in-title"
    >
      <h1
        id="sign-in-title"
        class="mb-5 uppercase font-display text-heading-3xl"
      >
        Sign in
      </h1>
      <SignInForm @signedIn="onSignedIn" />
    </section>
  </Container>
</template>
