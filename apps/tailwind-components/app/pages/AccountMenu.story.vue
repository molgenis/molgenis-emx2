<script setup lang="ts">
import { ref } from "vue";
import AccountMenu from "../components/AccountMenu.vue";
import Button from "../components/Button.vue";
import InputCheckbox from "../components/input/Checkbox.vue";
import InputString from "../components/input/String.vue";

const isSignedIn = ref<boolean>(true);
const iconOnly = ref<boolean>(false);
const hasCustomContent = ref<boolean>(false);
const email = ref<string>("user@example.com");
const signOutCount = ref<number>(0);

function onSignOut() {
  signOutCount.value++;
  isSignedIn.value = false;
}
</script>

<template>
  <Story
    title="AccountMenu"
    description="Header menu that shows a sign in button for visitors, or an account dropdown for signed in users."
  >
    <div class="flex flex-col gap-4 my-6 max-w-sm">
      <label class="flex items-center gap-2 text-title">
        <InputCheckbox id="account-menu-signed-in" v-model="isSignedIn" />
        Signed in
      </label>
      <label class="flex items-center gap-2 text-title">
        <InputCheckbox id="account-menu-icon-only" v-model="iconOnly" />
        Icon only
      </label>
      <label class="flex items-center gap-2 text-title">
        <InputCheckbox
          id="account-menu-custom-content"
          v-model="hasCustomContent"
        />
        Custom dropdown content
      </label>
      <label for="account-menu-email" class="text-title">Email</label>
      <InputString id="account-menu-email" v-model="email" />
    </div>

    <div class="flex justify-end p-6 bg-navigation">
      <AccountMenu
        :isSignedIn="isSignedIn"
        :email="email"
        :iconOnly="iconOnly"
        :hasCustomContent="hasCustomContent"
        @signOut="onSignOut"
      >
        <section class="flex flex-col gap-2 p-4">
          <div class="text-title-contrast">Custom content for {{ email }}</div>
          <a href="#" class="text-link hover:underline">Account settings</a>
          <Button size="small" type="primary" @click="onSignOut">
            Sign out
          </Button>
        </section>
      </AccountMenu>
    </div>

    <p class="mt-4 text-title" data-testid="sign-out-count">
      signOut emitted: {{ signOutCount }}
    </p>
  </Story>
</template>
