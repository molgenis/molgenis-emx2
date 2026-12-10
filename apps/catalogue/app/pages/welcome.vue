<script setup lang="ts">
import { navigateTo, useRoute } from "#app/composables/router";
import { useHead, useRuntimeConfig } from "#app";
import { computed } from "vue";
import { definePageMeta } from "#imports";
import Container from "../../../tailwind-components/app/components/Container.vue";
import Logo from "../../../tailwind-components/app/components/Logo.vue";
import PageHeader from "../../../tailwind-components/app/components/PageHeader.vue";
import Button from "../../../tailwind-components/app/components/Button.vue";
import FooterComponent from "../../../tailwind-components/app/components/FooterComponent.vue";
import FooterVersion from "../../../tailwind-components/app/components/FooterVersion.vue";
import PrivateAccountMenu from "../components/header/PrivateAccountMenu.vue";
import { useSignedInUser } from "../composables/useSignedInUser";

/**
 * Landing page of a private catalogue for visitors who are not signed in. It
 * requests no catalogue data, as the backend only gives that to signed in users.
 */
definePageMeta({
  middleware: [
    async function () {
      if (!useRuntimeConfig().public.privateCatalogue) {
        return navigateTo("/", { replace: true });
      }
      const { isSignedIn } = await useSignedInUser();
      if (isSignedIn.value) {
        return navigateTo("/", { replace: true });
      }
    },
  ],
});

const siteTitle = useRuntimeConfig().public.siteTitle as string;
const route = useRoute();
const signInLink = computed(() => ({
  path: "/login",
  query: { redirectTo: route.query.redirectTo ?? "/" },
}));

useHead({ title: "Welcome" });
</script>

<template>
  <div class="grow">
    <header class="antialiased xl:bg-navigation">
      <Container>
        <div class="flex items-center justify-between h-25">
          <Logo link="/welcome" :alt="siteTitle" />
          <PrivateAccountMenu />
        </div>
      </Container>
    </header>
    <Container>
      <PageHeader
        title="Welcome"
        description="The data in this catalogue is only available to signed in users. Sign in to search the collections, networks and variables in this catalogue."
        :truncate="false"
      >
        <template #suffix>
          <div class="flex justify-center lg:mt-5">
            <NuxtLink :to="signInLink">
              <Button label="Sign in" size="large" />
            </NuxtLink>
          </div>
        </template>
      </PageHeader>
    </Container>
  </div>
  <FooterComponent class="mt-[7.8125rem]">
    <ClientOnly>
      <FooterVersion />
    </ClientOnly>
  </FooterComponent>
</template>
