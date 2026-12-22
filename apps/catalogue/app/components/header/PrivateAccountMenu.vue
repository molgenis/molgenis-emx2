<script setup lang="ts">
import { navigateTo } from "#app/composables/router";
import AccountMenu from "../../../../tailwind-components/app/components/AccountMenu.vue";
import { useSignedInUser } from "../../composables/useSignedInUser";

defineProps<{ iconOnly?: boolean }>();

const { email, isSignedIn, signOut } = await useSignedInUser();

/**
 * Load the welcome page from the server, so no data of the signed out user
 * stays behind in the app.
 */
async function signOutToWelcome() {
  try {
    await signOut();
  } finally {
    await navigateTo("/welcome", { external: true, replace: true });
  }
}
</script>

<template>
  <AccountMenu
    :iconOnly="iconOnly"
    :isSignedIn="isSignedIn"
    :email="email"
    @signOut="signOutToWelcome"
  />
</template>
