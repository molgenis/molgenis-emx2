<script setup lang="ts">
import { navigateTo, useRoute } from "#app/composables/router";
import { definePageMeta } from "#imports";
import PageHeader from "../../../tailwind-components/app/components/PageHeader.vue";
import Container from "../../../tailwind-components/app/components/Container.vue";
import ContentBlock from "../../../tailwind-components/app/components/content/ContentBlock.vue";
import SignInForm from "../../../tailwind-components/app/components/SignInForm.vue";
import { useSettings } from "../../../tailwind-components/app/composables/useSettings";
import { oidcLoginUrl } from "../../../tailwind-components/app/utils/oidcLogin";
import { sanitizeRedirectPath } from "../../../tailwind-components/app/utils/redirect";

definePageMeta({
  middleware: [
    /**
     * With OIDC the backend handles the sign in. Only checked in the browser:
     * useSettings cannot reach the backend while the page is rendered on the
     * server, and Nuxt runs this middleware again in the browser.
     */
    async function (to) {
      if (import.meta.server) return;
      const settings = await useSettings();
      if (settings.value?.isOidcEnabled) {
        return navigateTo(oidcLoginUrl(to.query.redirectTo), {
          external: true,
          replace: true,
        });
      }
    },
  ],
});

const route = useRoute();

function redirectPath(): string {
  try {
    return sanitizeRedirectPath(route.query.redirectTo ?? "/");
  } catch {
    return "/";
  }
}

function onSignedIn() {
  navigateTo(redirectPath(), { external: true, replace: true });
}
</script>

<template>
  <Container class="flex flex-col items-center w-full">
    <PageHeader title="Sign in" />
    <ContentBlock class="w-full lg:w-6/12" title="">
      <SignInForm @signedIn="onSignedIn" />
    </ContentBlock>
  </Container>
</template>
