import { mountSuspended, registerEndpoint } from "@nuxt/test-utils/runtime";
import { describe, expect, it } from "vitest";
import { defineComponent, h, ref } from "vue";
import {
  filterMenuForUser,
  useLayoutMenu,
} from "../../../app/composables/useLayoutMenu";
import type { MenuItem } from "../../../types/types";

const menu: MenuItem[] = [
  { label: "Tables", location: "/pet%20store" },
  { label: "Schema", location: "pet%20store/schema", role: "Viewer" },
  {
    label: "Up/Download",
    location: "pet%20store/updownload",
    role: "Editor",
  },
  {
    label: "More",
    location: "",
    submenu: [
      { label: "Tasks", location: "pet%20store/tasks", role: "Manager" },
    ],
  },
];

function labels(items: MenuItem[]): string[] {
  return items.map((item) => item.label);
}

describe("filterMenuForUser", () => {
  it("hides items with a role and drops submenus left empty", () => {
    expect(labels(filterMenuForUser(menu, false, []))).toEqual(["Tables"]);
  });

  it("shows everything to an admin", () => {
    expect(filterMenuForUser(menu, true, [])).toEqual(menu);
  });

  it("shows items for the roles the user has on the current schema", () => {
    expect(
      labels(filterMenuForUser(menu, false, ["Viewer", "Editor"]))
    ).toEqual(["Tables", "Schema", "Up/Download"]);
  });
});

registerEndpoint("/vcfdemo/graphql", () => ({ data: { _settings: [] } }));

describe("useLayoutMenu", () => {
  it.each([["Count"], ["Aggregator"], ["Range"], ["Exists"]])(
    "offers Beacon to a user whose only role is %s",
    async (role) => {
      const MenuLabels = defineComponent({
        async setup() {
          const { userMenuItems } = await useLayoutMenu(
            ref("vcfdemo"),
            ref(false),
            ref([role])
          );
          return () =>
            h(
              "ul",
              userMenuItems.value.map((item) => h("li", item.label))
            );
        },
      });

      const wrapper = await mountSuspended(MenuLabels, { route: "/vcfdemo" });

      expect(wrapper.findAll("li").map((item) => item.text())).toEqual([
        "Tables",
        "Beacon",
        "GraphQL",
        "Help",
      ]);
    }
  );
});
