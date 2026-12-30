import { assertMenu } from "../utils/typeUtils";
import type { Menu } from "../../types/types";
import { useSchemaSettings } from "./useSchemaSettings";
import { useSettingsDocument } from "./useSettingsDocument";
import { useRoute } from "#app";
import { ref, watch } from "vue";

const MENU_SETTING_KEY = "tw-menu";
const MOBILE_MENU_SETTING_KEY = "tw-mobile-menu";
export const MAX_MOBILE_MENU_ITEMS = 3;

function parseMenuItems(menuJson: string): Menu {
  try {
    const menu = JSON.parse(menuJson);
    assertMenu(menu);
    return menu;
  } catch (error) {
    console.error("Error parsing menu JSON", error);
    throw error;
  }
}

/**
 * The mobile menu is optional, so an invalid setting hides the mobile menu row
 * instead of breaking the page: it must be a valid menu with at most
 * MAX_MOBILE_MENU_ITEMS items and no submenus.
 */
export function parseMobileMenuItems(menuSetting: unknown): Menu {
  if (typeof menuSetting !== "string") {
    return [];
  }
  try {
    const menu = JSON.parse(menuSetting);
    assertMenu(menu);
    return toMobileMenu(menu);
  } catch {
    return [];
  }
}

function toMobileMenu(menu: Menu): Menu {
  const hasSubmenu = menu.some((item) => (item.submenu?.length ?? 0) > 0);
  return menu.length <= MAX_MOBILE_MENU_ITEMS && !hasSubmenu ? menu : [];
}

// the settings document leaves out blank values, such as the location of a submenu parent
function fromDocument(value: unknown): Menu | undefined {
  if (!Array.isArray(value) || value.length === 0) {
    return undefined;
  }
  return value.map((item) => ({
    ...item,
    location: item.location ?? "",
    submenu: fromDocument(item.submenu),
  }));
}

async function fetchMenus(
  schema: string
): Promise<{ menu: Menu; mobileMenu: Menu }> {
  const document = await useSettingsDocument(schema);
  const documentMenu = fromDocument(document.menu);
  const documentMobileMenu = fromDocument(document.mobileMenu);
  const schemaSettings = await useSchemaSettings(
    new Set([MENU_SETTING_KEY, MOBILE_MENU_SETTING_KEY])
  );
  const menuSetting = schemaSettings?.value?.[MENU_SETTING_KEY];
  return {
    menu:
      documentMenu ??
      (typeof menuSetting === "string" ? parseMenuItems(menuSetting) : []),
    mobileMenu: documentMobileMenu
      ? toMobileMenu(documentMobileMenu)
      : parseMobileMenuItems(schemaSettings?.value?.[MOBILE_MENU_SETTING_KEY]),
  };
}

export const useMenu = async () => {
  const route = useRoute();
  const menu = ref<Menu>([]);
  const mobileMenu = ref<Menu>([]);

  watch(
    () => route.params.schema,
    async (newSchema) => {
      if (newSchema) {
        const menus = await fetchMenus(String(newSchema));
        menu.value = menus.menu;
        mobileMenu.value = menus.mobileMenu;
      } else {
        menu.value = [];
        mobileMenu.value = [];
      }
    },
    { immediate: true }
  );

  return { menu, mobileMenu };
};
