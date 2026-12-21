import { useAsyncData } from "nuxt/app";
import { computed, type Ref } from "vue";
import { useMenu } from "../composables/useMenu";
import type { MenuItem } from "../../types/types";
import { resolveLinkType } from "../utils/typeUtils";

const DEFAULT_MAIN_MENU: MenuItem[] = [
  { label: "Databases", location: "/" },
  {
    label: "API",
    location: "apps/graphql-playground",
    linkType: "internalPageLink",
  },
  {
    label: "Components (for developers)",
    location: "apps/tailwind-components",
    linkType: "internalPageLink",
  },
  { label: "Help", location: "apps/docs", linkType: "internalPageLink" },
  {
    label: "Classic UI",
    location: "apps/central/",
    linkType: "internalPageLink",
  },
  { label: "Admin", location: "/admin", role: "Admin" },
];

const VARIANT_TABLE_ID = "VariantObservations";

async function schemaHasVariants(schemaId: string): Promise<boolean> {
  if (!schemaId) {
    return false;
  }
  try {
    const response = await $fetch<{
      data?: { _schema?: { tables?: { id: string }[] } };
    }>(`/${schemaId}/graphql`, {
      method: "POST",
      body: { query: "{_schema{tables{id}}}" },
    });
    return (response?.data?._schema?.tables ?? []).some(
      (table) => table.id === VARIANT_TABLE_ID
    );
  } catch {
    return false;
  }
}

export async function useLayoutMenu(
  schema: Ref<string>,
  isAdmin: Ref<boolean>,
  schemaRoles: Ref<string[]>
) {
  const { menu, mobileMenu } = await useMenu();
  const { data: hasVariants } = await useAsyncData(
    () => `schema-has-variants:${schema.value}`,
    () => schemaHasVariants(schema.value),
    { default: () => false, watch: [schema] }
  );

  const defaultSchemaMenu = computed<MenuItem[]>(() => [
    { label: "Tables", location: `/${schema.value}` },
    {
      label: "Schema",
      location: `${schema.value}/schema`,
      linkType: "internalPageLink",
      role: "Viewer",
    },
    {
      label: "SHACL",
      location: `/${schema.value}/shacl`,
      role: "Viewer",
    },
    {
      label: "Up/Download",
      location: `/${schema.value}/updownload`,
      role: "Viewer",
    },
    {
      label: "Reports",
      location: `${schema.value}/reports`,
      linkType: "internalPageLink",
      role: "Viewer",
    },
    ...(hasVariants.value
      ? [{ label: "Beacon", location: `/${schema.value}/beacon` }]
      : []),
    {
      label: "Jobs & Scripts",
      location: `${schema.value}/tasks`,
      linkType: "internalPageLink",
      role: "Manager",
    },
    {
      label: "Settings",
      location: `${schema.value}/settings`,
      linkType: "internalPageLink",
      role: "Manager",
    },
    {
      label: "GraphQL",
      location: `${schema.value}/graphql-playground`,
      linkType: "internalPageLink",
    },
    {
      label: "Analytics",
      location: `/${schema.value}/analytics`,
      role: "Manager",
    },
    {
      label: "Pages",
      location: `apps/ui/cms/pages`,
      linkType: "internalPageLink",
      role: "Manager",
    },
    {
      label: "Help",
      location: `${schema.value}/docs`,
      linkType: "internalPageLink",
    },
  ]);

  const menuItems = computed<MenuItem[]>(() => {
    if (menu.value.length === 0) {
      return schema.value ? defaultSchemaMenu.value : DEFAULT_MAIN_MENU;
    }

    return menu.value.map((item) => {
      return {
        label: item.label,
        location: item.location,
        linkType: resolveLinkType(item),
        role: item.role,
        submenu: item.submenu,
      };
    });
  });

  const userMenuItems = computed(() =>
    filterMenuForUser(menuItems.value, isAdmin.value, schemaRoles.value)
  );

  const mobileMenuItems = computed(() =>
    filterMenuForUser(
      mobileMenu.value.map((item) => ({
        ...item,
        linkType: resolveLinkType(item),
      })),
      isAdmin.value,
      schemaRoles.value
    )
  );

  return {
    menuItems,
    userMenuItems,
    mobileMenuItems,
  };
}

export function filterMenuForUser(
  items: MenuItem[],
  isAdmin: boolean,
  schemaRoles: string[]
): MenuItem[] {
  if (isAdmin) {
    return items;
  }

  const isVisibleToUser = (item: MenuItem): boolean => {
    if (!item.role) {
      return true;
    }
    return schemaRoles.includes(item.role);
  };

  const removeInvisibleItems = (menu: MenuItem[]): MenuItem[] =>
    menu
      .filter(isVisibleToUser)
      .map((item) =>
        item.submenu && item.submenu.length > 0
          ? { ...item, submenu: removeInvisibleItems(item.submenu) }
          : item
      )
      .filter((item) => !item.submenu || item.submenu.length > 0);

  return removeInvisibleItems(items);
}
