import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { flushPromises, mount } from "@vue/test-utils";
import { h, ref, type Ref } from "vue";
import DashboardSaved from "../../../tailwind-components/app/components/dashboard/DashboardSaved.vue";
import DashboardPage from "../../../tailwind-components/app/components/dashboard/DashboardPage.vue";
import {
  loadSampleFields,
  loadSamplePaths,
  sampleQuery,
  SAMPLE_ROOTS,
} from "../../../tailwind-components/app/utils/dashboard/sampleGroupBy";
import fetchGraphql from "../../../tailwind-components/app/composables/fetchGraphql";
import type {
  DashboardState,
  DashboardSavedState,
  IDashboardPanel,
} from "../../../tailwind-components/types/dashboard";
import { useDashboards } from "../../app/composables/useDashboards";

vi.mock("../../../tailwind-components/app/composables/fetchGraphql", () => ({
  default: vi.fn(),
}));

const panel = (id: string, selected: string[] = []): IDashboardPanel => ({
  id,
  kind: "chart",
  layout: { height: 4, width: 1 },
  dimension: { path: ["status"] },
  view: "chart",
  order: "count",
  selected,
});

const saved: DashboardSavedState = {
  root: "Collections",
  panels: [panel("p1")],
};

const setting = (name: string, role?: string, state = saved) => ({
  key: `dashboard.${name}`,
  value: JSON.stringify({ role, state }),
});

const store = new Map<string, string>();
const requests: { query: string; variables: any }[] = [];
let failWrites = false;
let serverMessage: string | null = null;
let holdNextRead: Promise<void> | null = null;

beforeEach(() => {
  store.clear();
  requests.length = 0;
  failWrites = false;
  serverMessage = null;
  holdNextRead = null;
  store.set("menu", JSON.stringify({ state: saved }));
  vi.mocked(fetchGraphql).mockImplementation(
    async (_schema: string, query: string, variables: any) => {
      requests.push({ query, variables });
      if (!query.startsWith("mutation")) {
        const answer = {
          _settings: [...store].map(([key, value]) => ({ key, value })),
        };
        const held = holdNextRead;
        holdNextRead = null;
        await held;
        return answer;
      }
      if (failWrites) {
        throw Object.assign(new Error("Could not fetch graphql"), {
          cause: serverMessage
            ? { response: { _data: { errors: [{ message: serverMessage }] } } }
            : new Error("offline"),
        });
      }
      for (const { key, value } of variables.change ?? [])
        store.set(key, value);
      for (const { key } of variables.drop ?? []) store.delete(key);
      return {};
    }
  );
});

afterEach(() => {
  vi.restoreAllMocks();
});

const writes = () =>
  requests.filter(({ query }) => query.startsWith("mutation"));

interface ISetup {
  settings?: ReturnType<typeof setting>[];
  admin?: boolean;
  roles?: string[];
  state?: Partial<DashboardState>;
  lateUrl?: boolean;
  load?: boolean;
}

async function setup({
  settings = [],
  admin = false,
  roles = ["Viewer", "Manager"],
  state = {},
  lateUrl = false,
  load = true,
}: ISetup = {}) {
  settings.forEach(({ key, value }) => store.set(key, value));
  const page: Ref<DashboardState> = ref({
    ...saved,
    dashboard: null,
    ...state,
  });
  const changes: DashboardState[] = [];
  const dashboards = useDashboards(
    "catalogue-demo",
    {
      get value() {
        return page.value;
      },
      set value(next: DashboardState) {
        changes.push(next);
        if (lateUrl) setTimeout(() => (page.value = next));
        else page.value = next;
      },
    } as Ref<DashboardState>,
    {
      admin: ref(admin),
      roles: ref(roles),
      schemaRoles: ref(["Viewer", "Editor", "Manager", "Owner"]),
    }
  );
  if (load) await dashboards.load();
  return { ...dashboards, page, changes };
}

describe("saving the dashboard under a name", () => {
  it("re-reads the settings, then writes one setting with the key and the JSON value, and opens it", async () => {
    const { bar, page } = await setup();
    requests.length = 0;
    expect(
      await bar.value.saveAs({ name: " Overview ", role: null })
    ).toBeNull();
    expect(requests.map(({ query }) => query.slice(0, 9))).toEqual([
      "{_setting",
      "mutation(",
    ]);
    expect(writes()[0]!.query).toContain("change(settings:$change)");
    expect(writes()[0]!.variables).toEqual({
      change: [
        {
          key: "dashboard.Overview",
          value: JSON.stringify({ state: saved }),
        },
      ],
    });
    expect(page.value.dashboard).toBe("Overview");
    expect(bar.value.names).toEqual(["Overview"]);
  });

  it("writes the chosen role", async () => {
    const { bar } = await setup();
    await bar.value.saveAs({ name: "Funding", role: "Manager" });
    expect(JSON.parse(writes()[0]!.variables.change[0].value)).toEqual({
      role: "Manager",
      state: saved,
    });
  });

  it.each([
    ["a duplicate in another case", "OVERVIEW", "already exists"],
    ["an empty name", "   ", "Enter a name"],
    ["a name of 101 characters", "x".repeat(101), "at most 100 characters"],
  ])("refuses %s at the field and writes nothing", async (_, name, message) => {
    const { bar } = await setup({ settings: [setting("Overview")] });
    expect(await bar.value.saveAs({ name, role: null })).toContain(message);
    expect(writes()).toEqual([]);
  });

  it("refuses a name that another user saved after the page loaded", async () => {
    const { bar } = await setup();
    store.set("dashboard.Funding", setting("Funding").value);
    expect(await bar.value.saveAs({ name: "funding", role: null })).toContain(
      "A dashboard named Funding already exists"
    );
    expect(writes()).toEqual([]);
  });

  it("overwrites the state of the opened dashboard and keeps the role the settings hold now", async () => {
    const { bar, page } = await setup({
      settings: [setting("Overview", "Viewer")],
      state: { dashboard: "Overview", panels: [panel("p1", ["Active"])] },
    });
    store.set("dashboard.Overview", setting("Overview", "Manager").value);
    await bar.value.save();
    expect(JSON.parse(store.get("dashboard.Overview")!)).toEqual({
      role: "Manager",
      state: { root: "Collections", panels: [panel("p1", ["Active"])] },
    });
    expect(page.value.dashboard).toBe("Overview");
  });

  it("says so on the page when the opened dashboard was deleted meanwhile", async () => {
    const { bar } = await setup({
      settings: [setting("Overview")],
      state: { dashboard: "Overview" },
    });
    store.delete("dashboard.Overview");
    await bar.value.save();
    expect(bar.value.message).toContain("no longer exists");
    expect(writes()).toEqual([]);
  });
});

describe("the list of saved dashboards", () => {
  it("lists the three dashboard.* keys by name and leaves the other key out", async () => {
    const { bar } = await setup({
      settings: [setting("Sites"), setting("Funding"), setting("Overview")],
    });
    expect(bar.value.names).toEqual(["Funding", "Overview", "Sites"]);
  });

  it("opens a pick with its root, panels and name in one state change", async () => {
    const other: DashboardSavedState = {
      root: "Networks",
      panels: [panel("p9", ["Lost"])],
    };
    const { bar, changes, page } = await setup({
      settings: [setting("Other", undefined, other)],
    });
    bar.value.open("Other");
    expect(changes).toEqual([{ ...other, dashboard: "Other" }]);
    expect(page.value).toEqual({ ...other, dashboard: "Other" });
  });

  it("asks before it replaces panels that differ from the saved dashboard, and only then", async () => {
    const settings = [setting("Overview"), setting("Other")];
    const none = await setup({ settings, state: { panels: [] } });
    expect(none.bar.value.losing).toBe(0);

    const same = await setup({ settings, state: { dashboard: "Overview" } });
    expect(same.bar.value.losing).toBe(0);

    const edited = await setup({
      settings,
      state: {
        dashboard: "Overview",
        panels: [panel("p1", ["Active"]), panel("p2")],
      },
    });
    expect(edited.bar.value.losing).toBe(2);

    const unsaved = await setup({ settings, state: { dashboard: null } });
    expect(unsaved.bar.value.losing).toBe(1);
  });

  it("opens the saved dashboard of a URL that has the name and no panels", async () => {
    const { page } = await setup({
      settings: [setting("Overview")],
      state: { dashboard: "Overview", panels: [] },
    });
    expect(page.value).toEqual({ ...saved, dashboard: "Overview" });
  });

  it("keeps the panels of a URL that has panels and a name", async () => {
    const mine = [panel("p5", ["Lost"])];
    const { page, changes } = await setup({
      settings: [setting("Overview")],
      state: { dashboard: "Overview", panels: mine },
    });
    expect(changes).toEqual([]);
    expect(page.value.panels).toEqual(mine);
  });

  it("says no dashboard has that name, and keeps the panels of the URL", async () => {
    const mine = [panel("p5")];
    const { bar, page } = await setup({
      settings: [setting("Overview")],
      state: { dashboard: "Gone", panels: mine },
    });
    expect(bar.value.message).toBe("No saved dashboard named Gone");
    expect(bar.value.opened).toBeNull();
    expect(page.value.panels).toEqual(mine);
  });
});

describe("the changed mark", () => {
  const edited = { dashboard: "Overview", panels: [panel("p1", ["Active"])] };

  it("is on for a manager when a panel changed, off when nothing changed, and off for a viewer", async () => {
    const settings = [setting("Overview", "Viewer")];
    const manager = await setup({ settings, state: edited });
    expect(manager.bar.value.changed).toBe(true);
    const untouched = await setup({
      settings,
      state: { dashboard: "Overview" },
    });
    expect(untouched.bar.value.changed).toBe(false);
    const viewer = await setup({ settings, roles: ["Viewer"], state: edited });
    expect(viewer.bar.value.opened).toBe("Overview");
    expect(viewer.bar.value.changed).toBe(false);
  });

  it("goes off when the dashboard is saved", async () => {
    const { bar } = await setup({
      settings: [setting("Overview")],
      state: edited,
    });
    expect(bar.value.changed).toBe(true);
    await bar.value.save();
    expect(bar.value.changed).toBe(false);
  });
});

describe("renaming, re-scoping and deleting", () => {
  it("writes the new key and drops the old one in one request, and keeps the saved state", async () => {
    const { bar, page } = await setup({
      settings: [setting("Overview", "Viewer")],
      state: { dashboard: "Overview", panels: [panel("p1", ["Active"])] },
    });
    requests.length = 0;
    expect(
      await bar.value.rename({ name: "Summary", role: "Manager" })
    ).toBeNull();
    expect(writes()).toHaveLength(1);
    expect(writes()[0]!.query).toContain("drop(settings:$drop)");
    expect([...store.keys()].sort()).toEqual(["dashboard.Summary", "menu"]);
    expect(JSON.parse(store.get("dashboard.Summary")!)).toEqual({
      role: "Manager",
      state: saved,
    });
    expect(page.value.dashboard).toBe("Summary");
  });

  it("allows a change of case alone, and a change of role alone", async () => {
    const { bar } = await setup({
      settings: [setting("Overview")],
      state: { dashboard: "Overview" },
    });
    expect(await bar.value.rename({ name: "OVERVIEW", role: null })).toBeNull();
    expect([...store.keys()].sort()).toEqual(["dashboard.OVERVIEW", "menu"]);
    expect(
      await bar.value.rename({ name: "OVERVIEW", role: "Editor" })
    ).toBeNull();
    expect(JSON.parse(store.get("dashboard.OVERVIEW")!).role).toBe("Editor");
  });

  it("refuses a new name that another dashboard holds", async () => {
    const { bar } = await setup({
      settings: [setting("Overview"), setting("Sites")],
      state: { dashboard: "Overview" },
    });
    expect(await bar.value.rename({ name: "sites", role: null })).toContain(
      "already exists"
    );
    expect(writes()).toEqual([]);
  });

  it("drops the key on delete, clears the name from the page and keeps the panels", async () => {
    const mine = [panel("p1", ["Active"])];
    const { bar, page } = await setup({
      settings: [setting("Overview")],
      state: { dashboard: "Overview", panels: mine },
    });
    await bar.value.remove();
    expect(writes()[0]!.variables).toEqual({
      drop: [{ key: "dashboard.Overview" }],
    });
    expect(page.value).toEqual({
      root: "Collections",
      panels: mine,
      dashboard: null,
    });
    expect(bar.value.names).toEqual([]);
  });

  it.each(["save", "remove"] as const)(
    "shows a message on the page and re-reads the list when %s fails",
    async (action) => {
      vi.spyOn(console, "error").mockImplementation(() => {});
      const { bar } = await setup({
        settings: [setting("Overview")],
        state: { dashboard: "Overview" },
      });
      failWrites = true;
      store.set("dashboard.Added", setting("Added").value);
      requests.length = 0;
      await bar.value[action]();
      expect(bar.value.message).toMatch(/^Could not (save|delete)/);
      expect(requests.at(-1)!.query).toBe("{_settings{key value}}");
      expect(bar.value.names).toEqual(["Added", "Overview"]);
    }
  );

  it("shows a message on the page when a rename fails", async () => {
    vi.spyOn(console, "error").mockImplementation(() => {});
    const { bar } = await setup({
      settings: [setting("Overview")],
      state: { dashboard: "Overview" },
    });
    failWrites = true;
    const refusal = await bar.value.rename({ name: "Summary", role: null });
    expect(bar.value.message).toMatch(/^Could not rename/);
    expect(refusal).toBe(bar.value.message);
  });

  it.each([
    ["save", "Could not save the dashboard. Try again."],
    ["saveAs", "Could not save the dashboard. Try again."],
    ["rename", "Could not rename the dashboard. Try again."],
    ["remove", "Could not delete the dashboard. Try again."],
  ] as const)(
    "adds the message of the server after the fixed text when %s fails, and shows only the fixed text without one",
    async (action, fixed) => {
      vi.spyOn(console, "error").mockImplementation(() => {});
      const { bar } = await setup({
        settings: [setting("Overview")],
        state: { dashboard: "Overview" },
      });
      const run = () =>
        action === "save" || action === "remove"
          ? bar.value[action]()
          : bar.value[action]({ name: "Other", role: null });
      failWrites = true;
      serverMessage = "Permission denied for user viewer";
      await run();
      expect(bar.value.message).toBe(
        `${fixed} Permission denied for user viewer`
      );
      serverMessage = null;
      await run();
      expect(bar.value.message).toBe(fixed);
    }
  );

  it("tells a failed Save as apart from a written one, so the form can stay open", async () => {
    vi.spyOn(console, "error").mockImplementation(() => {});
    const { bar } = await setup();
    failWrites = true;
    expect(await bar.value.saveAs({ name: "Funding", role: null })).toMatch(
      /^Could not save/
    );
    failWrites = false;
    expect(await bar.value.saveAs({ name: "Funding", role: null })).toBeNull();
  });

  it.each(["rename", "remove"] as const)(
    "never says the old name is missing after a %s, while the URL still holds it",
    async (action) => {
      const { bar, page } = await setup({
        settings: [setting("Overview")],
        state: { dashboard: "Overview" },
        lateUrl: true,
      });
      await (action === "rename"
        ? bar.value.rename({ name: "Summary", role: null })
        : bar.value.remove());
      expect(page.value.dashboard).toBe("Overview");
      expect(bar.value.message).toBeNull();
      await new Promise((done) => setTimeout(done));
      expect(bar.value.message).toBeNull();
    }
  );

  it("says the old name is missing again when a link to it is opened later", async () => {
    const { bar, page } = await setup({
      settings: [setting("Overview")],
      state: { dashboard: "Overview" },
    });
    await bar.value.remove();
    page.value = { ...page.value, dashboard: "Overview" };
    expect(bar.value.message).toBe("No saved dashboard named Overview");
  });

  it("drops a first read that answers after a save", async () => {
    let release = () => {};
    holdNextRead = new Promise((done) => (release = done));
    const { bar, load } = await setup({ load: false });
    const slow = load();
    expect(await bar.value.saveAs({ name: "Early", role: null })).toBeNull();
    release();
    await slow;
    expect(bar.value.names).toEqual(["Early"]);
  });
});

describe("who sees Save, Save as, Rename and Delete", () => {
  it.each([
    ["admin", true, [], true],
    ["Owner", false, ["Owner", "Manager", "Viewer"], true],
    ["Manager", false, ["Manager", "Viewer"], true],
    ["Editor", false, ["Editor", "Viewer"], false],
    ["Viewer", false, ["Viewer"], false],
    ["Count", false, ["Count"], false],
    ["anonymous", false, [], false],
  ])("%s", async (_, admin, roles, allowed) => {
    const { bar } = await setup({ admin, roles });
    expect(bar.value.canManage).toBe(allowed);
    const wrapper = mount(DashboardPage, {
      props: {
        modelValue: { ...saved, dashboard: null },
        query: sampleQuery,
        rootTables: SAMPLE_ROOTS,
        loadPaths: loadSamplePaths,
        loadFields: loadSampleFields,
        tableLink: () => "",
      },
      slots: { dashboards: () => h(DashboardSaved, bar.value) },
    });
    await flushPromises();
    const labels = wrapper.findAll("button").map((button) => button.text());
    ["Save", "Save as", "Rename", "Delete"].forEach((label) =>
      expect(labels.includes(label)).toBe(allowed)
    );
    expect(labels).not.toContain("Add panel");
    expect(wrapper.find("[data-panel-menu]").exists()).toBe(true);
    wrapper.unmount();
  });
});

describe("a dashboard scoped to a role the manager does not hold", () => {
  const board = setting("Board", "Owner");
  const managing = ["Viewer", "Manager"];

  it("is listed for a Manager with its role, and for a Viewer not at all", async () => {
    const manager = await setup({ settings: [board], roles: managing });
    expect(manager.bar.value.names).toEqual(["Board"]);
    expect(manager.bar.value.scopes).toEqual({ Board: "Owner" });
    const viewer = await setup({ settings: [board], roles: ["Viewer"] });
    expect(viewer.bar.value.names).toEqual([]);
    expect(viewer.bar.value.scopes).toEqual({});
  });

  it("can be renamed and deleted by that Manager", async () => {
    const { bar } = await setup({
      settings: [board],
      roles: managing,
      state: { dashboard: "Board" },
    });
    expect(bar.value.opened).toBe("Board");
    expect(
      await bar.value.rename({ name: "Council", role: "Owner" })
    ).toBeNull();
    expect([...store.keys()].sort()).toEqual(["dashboard.Council", "menu"]);
    await bar.value.remove();
    expect([...store.keys()]).toEqual(["menu"]);
  });

  it("stays listed after the Manager saves it under a role the Manager does not hold", async () => {
    const { bar } = await setup({ roles: managing });
    await bar.value.saveAs({ name: "Custom", role: "Owner" });
    expect(bar.value.names).toEqual(["Custom"]);
    expect(bar.value.message).toBeNull();
  });
});

describe("who sees which saved dashboard", () => {
  const settings = [
    setting("Open"),
    setting("ForViewers", "Viewer"),
    setting("ForManagers", "Manager"),
  ];

  it.each([
    ["anonymous", false, [], ["Open"]],
    ["a Viewer", false, ["Viewer"], ["ForViewers", "Open"]],
    [
      "a Manager",
      false,
      ["Viewer", "Manager"],
      ["ForManagers", "ForViewers", "Open"],
    ],
    ["admin", true, [], ["ForManagers", "ForViewers", "Open"]],
  ])("lists for %s", async (_, admin, roles, names) => {
    const { bar } = await setup({ settings, admin, roles });
    expect(bar.value.names).toEqual(names);
  });
});
