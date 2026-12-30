import { useSettings } from "./useSettings";
import { useSchemaSettings } from "./useSchemaSettings";
import { useSettingsDocument } from "./useSettingsDocument";
import type { Settings } from "../../types/types";

const LOGO_URL_SETTING = "logoURL";
const LOGO_URL_DARK_SETTING = "logoURLDark";
const LOGO_SETTINGS = [LOGO_URL_SETTING, LOGO_URL_DARK_SETTING];

export interface LogoUrls {
  light?: string;
  dark?: string;
}

function toUrl(settings: Settings | undefined, key: string) {
  const value = settings?.[key];
  return typeof value === "string" && value ? value : undefined;
}

function toLogoUrls(settings?: Settings): LogoUrls | undefined {
  const light = toUrl(settings, LOGO_URL_SETTING);
  if (!light) {
    return undefined;
  }
  return { light, dark: toUrl(settings, LOGO_URL_DARK_SETTING) };
}

/**
 * The light and dark logo are taken as a pair, from the schema settings when
 * the schema sets a logo and else from the system settings, so a schema logo
 * is never shown next to the dark logo of another brand.
 */
export async function useLogo(schema?: string | string[]): Promise<LogoUrls> {
  if (schema) {
    const { logo, logoDark } = await useSettingsDocument(String(schema));
    if (typeof logo === "string" && logo) {
      const dark = typeof logoDark === "string" ? logoDark : undefined;
      return { light: logo, dark };
    }

    const schemaSettings = await useSchemaSettings(new Set(LOGO_SETTINGS));
    const schemaLogo = toLogoUrls(schemaSettings?.value);
    if (schemaLogo) {
      return schemaLogo;
    }
  }

  const systemSettings = await useSettings(new Set(LOGO_SETTINGS));
  return toLogoUrls(systemSettings.value) ?? {};
}
