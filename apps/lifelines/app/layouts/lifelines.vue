<script setup lang="ts">
import AccountMenu from "../../../tailwind-components/app/components/AccountMenu.vue";
import BackgroundGradient from "../../../tailwind-components/app/components/BackgroundGradient.vue";
import Banner from "../../../tailwind-components/app/components/Banner.vue";
import FooterComponent from "../../../tailwind-components/app/components/FooterComponent.vue";
import FooterVersion from "../../../tailwind-components/app/components/FooterVersion.vue";
import Header from "../../../tailwind-components/app/components/Header.vue";
import Logo from "../../../tailwind-components/app/components/Logo.vue";
import LogoMobile from "../../../tailwind-components/app/components/LogoMobile.vue";
import { useBanner } from "../../../tailwind-components/app/composables/useBanner";
import { useLayoutState } from "../../../tailwind-components/app/composables/useLayoutState";

const banner = useBanner();
const { isSignedIn, logoUrls, session, signOut } = await useLayoutState();
</script>

<template>
  <div class="overflow-x-clip min-h-screen bg-base-gradient relative">
    <div
      class="absolute top-0 left-0 z-10 w-screen h-screen overflow-hidden opacity-background-gradient"
    >
      <BackgroundGradient class="z-10" />
    </div>
    <div class="z-30 relative min-h-screen flex flex-col">
      <Header wide>
        <template #logo>
          <Logo link="/" :image="logoUrls.light" :imageDark="logoUrls.dark" />
        </template>
        <template #logo-mobile>
          <LogoMobile
            link="/"
            :image="logoUrls.light"
            :imageDark="logoUrls.dark"
          />
        </template>
        <!-- Takes the place of the menu button, to keep the account button on the right -->
        <template #nav-hamburger><div /></template>
        <template #account="{ iconOnly }">
          <AccountMenu
            :iconOnly="iconOnly"
            :isSignedIn="isSignedIn"
            :email="session?.email"
            @signOut="signOut"
          />
        </template>
      </Header>

      <main class="grow">
        <Banner v-if="banner" v-html="banner" />
        <slot />
      </main>

      <FooterComponent class="mt-[7.8125rem]">
        <FooterVersion />
      </FooterComponent>
    </div>
  </div>
</template>
