<script setup lang="ts">
import { ref } from "vue";
import Button from "./Button.vue";
import InputString from "./input/String.vue";

interface ISigninResponse {
  data?: { signin?: { status: string; message: string } };
}

const emit = defineEmits<{ signedIn: [] }>();

const username = ref("");
const password = ref("");
const error = ref("");
const isLoading = ref(false);

async function signin() {
  if (!username.value || !password.value) {
    error.value = "Email and password should be filled in";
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
        variables: { email: username.value, password: password.value },
      },
    });
    if (response.data?.signin?.status === "SUCCESS") {
      emit("signedIn");
    } else {
      error.value = response.data?.signin?.message || "Unknown error";
    }
  } catch (cause) {
    error.value = `Could not reach the server to sign in: ${cause}`;
  } finally {
    isLoading.value = false;
  }
}
</script>

<template>
  <form class="flex flex-col gap-4" @submit.prevent="signin">
    <InputString
      id="username"
      placeholder="Username"
      :required="true"
      v-model="username"
      autofocus
      autocomplete="username"
    />
    <InputString
      id="password"
      type="password"
      autocomplete="current-password"
      placeholder="Password"
      :required="true"
      v-model="password"
    />
    <Button type="primary" size="medium" :disabled="isLoading">Sign in</Button>
    <div class="text-invalid" role="alert">
      {{ error }}
    </div>
  </form>
</template>
