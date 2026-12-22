<template>
  <div class="overflow-x-clip min-h-screen bg-base-gradient relative">
    <div
      class="absolute top-0 left-0 z-10 w-screen h-screen overflow-hidden opacity-background-gradient"
    >
      <BackgroundGradient class="z-10" />
    </div>
    <div class="z-30 relative min-h-screen flex flex-col">
      <Header>
        <template #logo>
          <Logo link="/" :image="logoUrls.light" :imageDark="logoUrls.dark" />
        </template>
        <template #nav>
          <Navigation :navigation="userMenuItems" />
        </template>

        <template #account="{ iconOnly }">
          <AccountMenu
            :iconOnly="iconOnly"
            :has-custom-content="hasAccountDropdownSlot"
            :isSignedIn="isSignedIn"
            :email="session?.email"
            @signOut="signOut"
          >
            <slot name="account-dropdown" />
          </AccountMenu>
        </template>
        <template #logo-mobile>
          <LogoMobile
            link="/"
            :image="logoUrls.light"
            :imageDark="logoUrls.dark"
          />
        </template>
        <template #nav-mobile>
          <Navigation :navigation="userMenuItems" />
        </template>
        <template #nav-hamburger>
          <HeaderHamburgerMenu :navigation="userMenuItems" />
        </template>
        <template v-if="mobileMenuItems.length > 0" #nav-mobile-row>
          <Navigation :navigation="mobileMenuItems" :showMoreButton="false" />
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

<script setup lang="ts">
import { computed, useSlots } from "vue";
import BackgroundGradient from "../components/BackgroundGradient.vue";
import Header from "../components/Header.vue";
import Logo from "../components/Logo.vue";
import LogoMobile from "../components/LogoMobile.vue";
import Navigation from "../components/Navigation.vue";
import HeaderHamburgerMenu from "../components/HeaderHamburgerMenu.vue";
import FooterComponent from "../components/FooterComponent.vue";
import FooterVersion from "../components/FooterVersion.vue";
import AccountMenu from "../components/AccountMenu.vue";
import { useLayoutState } from "../composables/useLayoutState.js";
import { useBanner } from "../composables/useBanner.js";
import Banner from "../components/Banner.vue";

const {
  isSignedIn,
  logoUrls,
  mobileMenuItems,
  session,
  signOut,
  userMenuItems,
} = await useLayoutState();
const slots = useSlots();
const hasAccountDropdownSlot = computed(() => !!slots["account-dropdown"]);
const banner = await useBanner();
</script>
