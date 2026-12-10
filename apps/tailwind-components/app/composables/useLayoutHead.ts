import { useHead, tryUseNuxtApp } from "#app";
import type { RouteLocationNormalizedLoaded } from "vue-router";
import { useActiveUiTheme } from "./useUiTheme";
import { faviconForTheme } from "../utils/favicon";

export function useLayoutHead(route: RouteLocationNormalizedLoaded) {
  const nuxtApp = tryUseNuxtApp();
  if (!nuxtApp) {
    return;
  }

  const config = nuxtApp.$config;
  const uiTheme = useActiveUiTheme();

  const activeTheme = () =>
    (route.query.theme as string) ||
    uiTheme.value ||
    (config.public.emx2Theme as string) ||
    "";

  useHead({
    htmlAttrs: {
      "data-theme": activeTheme,
    },
    link: [
      { rel: "icon", href: () => faviconForTheme(activeTheme()) },
      { rel: "apple-touch-icon", href: () => faviconForTheme(activeTheme()) },
    ],
    titleTemplate: (titleChunk: string | undefined): string | null => {
      if (titleChunk && config.public.siteTitle) {
        return `${titleChunk} | ${config.public.siteTitle}`;
      } else if (titleChunk) {
        return titleChunk;
      } else if (config.public.siteTitle) {
        return config.public.siteTitle as string;
      } else {
        return "Emx2";
      }
    },
  });
}
