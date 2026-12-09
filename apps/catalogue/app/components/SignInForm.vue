<script setup lang="ts">
import { ref } from "vue";
import Container from "../../../tailwind-components/app/components/Container.vue";
import PageHeader from "../../../tailwind-components/app/components/PageHeader.vue";
import ContentBlock from "../../../tailwind-components/app/components/content/ContentBlock.vue";
import InputString from "../../../tailwind-components/app/components/input/String.vue";
import Button from "../../../tailwind-components/app/components/Button.vue";

interface ISigninResponse {
  data?: { signin?: { status: string; message: string } };
}

const email = ref("");
const password = ref("");
const error = ref("");
const isLoading = ref(false);

async function signIn() {
  if (!email.value || !password.value) {
    error.value = "Fill in your email and password to sign in.";
    return;
  }
  error.value = "";
  isLoading.value = true;
  try {
    const response = await $fetch<ISigninResponse>("/api/graphql", {
      method: "POST",
      body: {
        query:
          "mutation($email:String,$password:String){signin(email:$email,password:$password){status,message}}",
        variables: { email: email.value, password: password.value },
      },
    });
    if (response.data?.signin?.status === "SUCCESS") {
      // reload so the app starts again with the new session, on the same page
      window.location.reload();
      return;
    }
    error.value =
      response.data?.signin?.message ??
      "Signing in failed. Check your email and password and try again.";
  } catch {
    error.value =
      "The server could not be reached. Check your connection and try again.";
  } finally {
    isLoading.value = false;
  }
}
</script>

<template>
  <Container class="flex flex-col items-center">
    <PageHeader title="Sign in" />
    <ContentBlock class="w-full max-w-lg" title="">
      <p class="mb-4">Sign in to view this catalogue.</p>
      <form class="flex flex-col gap-4" @submit.prevent="signIn">
        <label for="sign-in-email" class="sr-only">Email</label>
        <InputString
          id="sign-in-email"
          v-model="email"
          placeholder="Email"
          autocomplete="username"
          :required="true"
          autofocus
        />
        <label for="sign-in-password" class="sr-only">Password</label>
        <InputString
          id="sign-in-password"
          v-model="password"
          type="password"
          placeholder="Password"
          autocomplete="current-password"
          :required="true"
        />
        <Button type="primary" size="medium" :disabled="isLoading">
          Sign in
        </Button>
        <p v-if="error" class="text-invalid" role="alert">{{ error }}</p>
      </form>
    </ContentBlock>
  </Container>
</template>
