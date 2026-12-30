<script setup lang="ts">
import { navigateTo, useRoute, useRouter } from "#app/composables/router";
import { useSession } from "../../../tailwind-components/app/composables/useSession";
import { useSettings } from "../../../tailwind-components/app/composables/useSettings";
import { definePageMeta } from "#imports";
import PageHeader from "../../../tailwind-components/app/components/PageHeader.vue";
import Container from "../../../tailwind-components/app/components/Container.vue";
import SignInForm from "../../../tailwind-components/app/components/SignInForm.vue";
import ContentBlock from "../../../tailwind-components/app/components/content/ContentBlock.vue";
import { oidcLoginUrl } from "../util/loginLinks";
import { sanitizeRedirectPath } from "../../../tailwind-components/app/utils/redirect";

const route = useRoute();

definePageMeta({
  middleware: [
    async function (to, from) {
      const settings = await useSettings();
      const router = useRouter();
      if (settings.value?.isOidcEnabled) {
        let redirectAfterLogin = window.location.href;
        if (to.query.reauthenticate === "true") {
          const url = router.resolve({
            name: "reauthenticated",
            query: {},
          });

          redirectAfterLogin = encodeURIComponent(url.href);
        }

        return navigateTo(oidcLoginUrl(redirectAfterLogin), {
          external: true,
        });
      }
    },
  ],
});

async function onSignedIn() {
  await (await useSession()).reload();

  // Send a message to the opener
  if (window && window.opener) {
    window.opener.postMessage(
      { status: "reAuthenticated" },
      window.location.origin // restrict to same origin
    );

    window.close();
  } else {
    route.query.redirectTo
      ? navigateTo({
          path: sanitizeRedirectPath(route.query.redirectTo),
          replace: true,
        })
      : navigateTo({ path: "/", replace: true });
  }
}
</script>
<template>
  <Container class="flex flex-col items-center">
    <PageHeader title="Login" />

    <ContentBlock class="w-6/12" title="">
      <SignInForm @signedIn="onSignedIn" />
    </ContentBlock>
  </Container>
</template>
