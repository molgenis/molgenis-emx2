import { useRuntimeConfig, useState } from "#app";
import type {
  CatalogueEnv,
  CatalogueSettings,
} from "../utils/catalogueSettings";

export function catalogueEnv(): CatalogueEnv {
  const pub = useRuntimeConfig().public;
  return {
    theme: pub.emx2Theme as string,
    logo: pub.emx2Logo as string,
    siteTitle: pub.siteTitle as string,
    cohortOnly: pub.cohortOnly === true,
    analyticsKey: (pub.analyticsKey as string | undefined) ?? "",
    analyticsProvider: (pub.analyticsProvider as string | undefined) ?? "",
    analyticsDomain: pub.analyticsDomain as string,
  };
}

// the settings plugin fills this state and never throws
export function useCatalogueSettings(): CatalogueSettings {
  return useState<CatalogueSettings>("catalogue-settings").value;
}
