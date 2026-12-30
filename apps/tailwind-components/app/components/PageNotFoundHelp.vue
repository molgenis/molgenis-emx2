<script setup lang="ts">
import { computed } from "vue";
import { useSession } from "../composables/useSession";
import { useSettings } from "../composables/useSettings";
import { isSignedInSession } from "../utils/session";
import Button from "./Button.vue";
import SignInForm from "./SignInForm.vue";

const { session, reload } = await useSession();
const [, settings] = await Promise.all([
  reload().catch((error) => console.error("Error reloading session", error)),
  useSettings().catch((error) =>
    console.error("Error loading settings", error)
  ),
]);

const isSignedIn = computed(() => isSignedInSession(session.value));
const isOidcEnabled = computed(() => settings?.value?.isOidcEnabled === true);

function reloadPage() {
  window.location.reload();
}

function signInWithOidc() {
  const currentPage = encodeURIComponent(window.location.href);
  window.location.assign(`/oidc-login?redirect=${currentPage}`);
}
</script>

<template>
  <p v-if="isSignedIn">You might need more permissions to view this page.</p>
  <div v-else class="flex flex-col gap-5">
    <p>You might need to sign in to view this page.</p>
    <Button
      v-if="isOidcEnabled"
      class="self-start"
      type="primary"
      size="medium"
      label="Sign in"
      @click="signInWithOidc"
    />
    <SignInForm v-else @signedIn="reloadPage" />
  </div>
</template>
