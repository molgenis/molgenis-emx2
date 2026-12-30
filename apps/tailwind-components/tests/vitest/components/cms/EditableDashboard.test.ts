import { mountSuspended } from "@nuxt/test-utils/runtime";
import { enableAutoUnmount, flushPromises, mount } from "@vue/test-utils";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { defineComponent, h } from "vue";

import ConfigurablePage from "../../../../app/components/cms/ConfigurablePage.vue";
import EditableDashboard from "../../../../app/components/cms/dashboard/EditableDashboard.vue";
import PageComponent from "../../../../app/components/cms/PageComponent.vue";
import { createComponentType } from "../../../../app/utils/cms/add";
import { resetCubeTypes } from "../../../../app/utils/dashboard/dimensionNodes";
import { sampleQuery } from "../../../../app/utils/dashboard/sampleCube";
import { decodeState } from "../../../../app/utils/dashboard/urlState";
import type { IDashboardPanel } from "../../../../types/dashboard";

const column = (id: string, label: string) => ({
  id,
  label,
  columnType: "ONTOLOGY",
  refSchemaId: "demo",
  refTableId: "Status",
});

const table = (schemaId: string, id: string) => ({
  id,
  schemaId,
  name: id,
  label: id,
  tableType: "DATA",
  columns: [column("status", "Status")],
});

const dashboardsTable = {
  id: "Dashboards",
  schemaId: "cms0265",
  name: "Dashboards",
  label: "Dashboards",
  description: "Dashboards of linked charts, pivot tables and count tiles",
  tableType: "DATA",
  columns: [
    {
      columnType: "SECTION",
      id: "mg_top_of_form",
      label: "_top",
      section: "mg_top_of_form",
      key: 0,
      table: "Dashboards",
      name: "mg_top_of_form",
      inherited: false,
    },
    {
      columnType: "STRING",
      id: "dashboardSchema",
      label: "dashboard schema",
      section: "mg_top_of_form",
      description:
        "Schema whose data the dashboard counts. Leave empty to use the schema of the page",
      key: 0,
      position: 62,
      table: "Dashboards",
      name: "dashboard schema",
      inherited: false,
    },
    {
      columnType: "TEXT",
      id: "dashboardState",
      label: "dashboard state",
      section: "mg_top_of_form",
      description:
        "Root table and panels of the dashboard, written by the page editor",
      key: 0,
      position: 63,
      table: "Dashboards",
      name: "dashboard state",
      inherited: false,
    },
    {
      columnType: "SELECT",
      id: "inBlock",
      label: "in block",
      section: "mg_top_of_form",
      description:
        "A link between the component and the block that associated with",
      key: 0,
      position: 143,
      refLabelDefault: "${id}",
      refSchemaId: "cms0265",
      refTableId: "Blocks",
      visible: "false",
      table: "Components",
      name: "in block",
      inherited: true,
    },
    {
      columnType: "AUTO_ID",
      id: "id",
      label: "id",
      section: "mg_top_of_form",
      description:
        "An value that identifies a specific instance of a component",
      key: 1,
      position: 144,
      required: "true",
      table: "Components",
      name: "id",
      inherited: true,
    },
    {
      columnType: "BOOL",
      id: "mg_draft",
      label: "mg_draft",
      section: "mg_top_of_form",
      key: 0,
      position: -5,
      table: "Components",
      name: "mg_draft",
      inherited: true,
    },
    {
      columnType: "STRING",
      id: "mg_insertedBy",
      label: "mg_insertedBy",
      section: "mg_top_of_form",
      key: 0,
      position: -4,
      table: "Components",
      name: "mg_insertedBy",
      inherited: true,
    },
    {
      columnType: "DATETIME",
      id: "mg_insertedOn",
      label: "mg_insertedOn",
      section: "mg_top_of_form",
      key: 0,
      position: -3,
      table: "Components",
      name: "mg_insertedOn",
      inherited: true,
    },
    {
      columnType: "STRING",
      id: "mg_updatedBy",
      label: "mg_updatedBy",
      section: "mg_top_of_form",
      key: 0,
      position: -2,
      table: "Components",
      name: "mg_updatedBy",
      inherited: true,
    },
    {
      columnType: "DATETIME",
      id: "mg_updatedOn",
      label: "mg_updatedOn",
      section: "mg_top_of_form",
      key: 0,
      position: -1,
      table: "Components",
      name: "mg_updatedOn",
      inherited: true,
    },
    {
      columnType: "STRING",
      id: "mg_tableclass",
      label: "mg_tableclass",
      section: "mg_top_of_form",
      key: 0,
      position: 10005,
      table: "Components",
      name: "mg_tableclass",
      inherited: true,
    },
  ],
};

const tables: Record<string, unknown[]> = {
  demo: [table("demo", "Collections")],
  cms0265: [table("cms0265", "Collections"), dashboardsTable],
  other: [table("other", "Samples")],
  twin: [{ ...table("twin", "Collections"), columns: [] }],
  copy: [table("copy", "Collections")],
};

const cubeType = (name: string, fields: Record<string, string>) => ({
  name,
  fields: Object.entries(fields).map(([field, type]) => ({
    name: field,
    type: { name: type },
  })),
});

const introspection = {
  __schema: {
    types: [
      cubeType("Collections_cube", {
        _count: "Int",
        status: "Status_cube_linked",
      }),
      cubeType("Status_cube_linked", { _count: "Int", name: "String" }),
    ],
  },
};

interface IRequest {
  schema: string;
  query: string;
  variables?: unknown;
}

const requests: IRequest[] = [];
const writeLog: string[] = [];
let dashboardWriteFails = false;
let countsFail = false;
let refusedCube: string | null = null;

const refusal = (status: number, message: string) =>
  Object.assign(new Error(`${status}`), {
    response: { status, _data: { errors: [{ message }] } },
  });

const UNREADABLE =
  "Schema 'hidden' unknown. Might you need to sign in or ask permission?";
const UNDEFINED_CUBE =
  "Validation error (FieldUndefined@[Collections_cube]) : Field 'Collections_cube' in type 'Query' is undefined";

async function write(query: string) {
  const table = /update\((\w+):/.exec(query)?.[1] ?? "other";
  writeLog.push(`start ${table}`);
  if (table === "Dashboards") {
    await new Promise((done) => setTimeout(done, 30));
    if (dashboardWriteFails) throw new Error("400 Bad Request");
  }
  writeLog.push(`end ${table}`);
  return { data: {} };
}

type Body = { query: string; variables?: unknown } | FormData;

async function answer(url: string, { body }: { body: Body }) {
  if (url === "/api/graphql") {
    return { data: { _session: { email: "admin", admin: true } } };
  }
  const schema = url.split("/")[1]!;
  const { query, variables } =
    body instanceof FormData
      ? {
          query: body.get("query") as string,
          variables: JSON.parse(body.get("variables") as string),
        }
      : body;
  requests.push({ schema, query, variables });
  if (schema === "hidden") throw refusal(404, UNREADABLE);
  if (query.startsWith("mutation")) return write(query);
  if (query.includes("ComponentOrders")) {
    return { data: { ComponentOrders: [] } };
  }
  if (query.includes("__schema")) return { data: introspection };
  if (refusedCube && query.includes("_cube") && query.includes(refusedCube)) {
    throw refusal(400, UNDEFINED_CUBE);
  }
  if (query.includes("_cube") && countsFail) throw new Error("400 Refused");
  if (query.includes("_cube")) return { data: await sampleQuery(query) };
  return { data: { _schema: { id: schema, tables: tables[schema] } } };
}

enableAutoUnmount(afterEach);

beforeEach(() => {
  requests.length = 0;
  writeLog.length = 0;
  dashboardWriteFails = false;
  countsFail = false;
  refusedCube = null;
  resetCubeTypes();
  vi.stubGlobal("$fetch", answer);
});

afterEach(() => {
  vi.unstubAllGlobals();
  document.body.innerHTML = "";
});

const settle = async () => {
  for (let i = 0; i < 6; i++) {
    await flushPromises();
    await new Promise((done) => setTimeout(done));
  }
};

const chart: IDashboardPanel = {
  id: "p1",
  kind: "chart",
  dimension: { path: ["status"] },
  view: "chart",
  order: "count",
  selected: [],
  layout: { height: 4, width: 1 },
};

const saved = JSON.stringify({ root: "Collections", panels: [chart] });

async function mountDashboard(
  dashboardState?: string,
  extra: Record<string, unknown> = {}
) {
  const wrapper = mount(EditableDashboard, {
    props: {
      id: "Dashboards-1",
      mg_tableclass: "demo.Dashboards",
      schema: "demo",
      isEditable: true,
      dashboardState,
      ...extra,
    },
    attachTo: document.body,
  });
  await settle();
  return wrapper;
}

type Wrapper = Awaited<ReturnType<typeof mountDashboard>>;

const written = (wrapper: Wrapper) => {
  const [text, field] = wrapper.emitted("updateText")!.at(-1)!;
  return { field, state: JSON.parse(text as string) };
};

const select = async (wrapper: Wrapper, group: string) => {
  await wrapper.find(`g[data-group="${group}"] path`).trigger("click");
  await settle();
};

const clearAll = async (wrapper: Wrapper) => {
  await wrapper
    .findAll("button")
    .find((button) => button.text() === "Clear all filters")!
    .trigger("click");
  await settle();
};

const panelIds = (wrapper: Wrapper) =>
  wrapper
    .findAll("[data-panel-id]")
    .map((panel) => panel.attributes("data-panel-id"));

describe("the editable CMS dashboard", () => {
  test("writes root and panels as JSON to dashboardState, selections included", async () => {
    const wrapper = await mountDashboard(saved);

    await select(wrapper, "Completed");

    expect(written(wrapper)).toEqual({
      field: "dashboardState",
      state: {
        root: "Collections",
        panels: [{ ...chart, selected: ["Completed"] }],
      },
    });
  });

  test("reads the JSON it wrote back to the same state", async () => {
    const first = await mountDashboard(saved);
    await select(first, "Completed");
    const json = first.emitted("updateText")!.at(-1)![0] as string;
    first.unmount();

    const second = await mountDashboard(json);
    await clearAll(second);

    expect(written(second).state).toEqual(JSON.parse(saved));
  });

  test("drops a malformed panel and keeps the rest", async () => {
    const wrapper = await mountDashboard(
      JSON.stringify({
        root: "Collections",
        panels: [chart, { id: "p2", kind: "pivot" }],
      })
    );

    expect(panelIds(wrapper)).toEqual(["p1"]);
  });

  test.each(["{nope", "null", ""])(
    "starts empty on the unreadable state %j",
    async (raw) => {
      const wrapper = await mountDashboard(raw);

      expect(wrapper.text()).toContain("Pick a root table to start.");
      expect(wrapper.emitted("updateText")).toBeUndefined();
    }
  );

  test("keeps a newer local edit when an older saved state arrives", async () => {
    const wrapper = await mountDashboard(saved);
    await select(wrapper, "Completed");
    const older = wrapper.emitted("updateText")!.at(-1)![0] as string;
    await select(wrapper, "Active");

    await wrapper.setProps({ dashboardState: older });
    await settle();
    await select(wrapper, "Planned");

    expect(written(wrapper).state.panels[0].selected).toEqual([
      "Completed",
      "Active",
      "Planned",
    ]);
  });

  test("counts in its own schema, and reloads the root tables when the schema changes", async () => {
    const wrapper = await mountDashboard(saved);
    expect(requests.filter(({ query }) => query.includes("_cube"))).not.toEqual(
      []
    );
    expect(new Set(requests.map(({ schema }) => schema))).toEqual(
      new Set(["demo"])
    );

    await wrapper.setProps({ dashboardSchema: "other" });
    await settle();

    expect(wrapper.text()).toContain("Table Collections does not exist");

    requests.length = 0;
    await wrapper.setProps({ dashboardSchema: "copy" });
    await settle();

    const counted = requests.filter(({ query }) => query.includes("_cube"));
    expect(new Set(counted.map(({ schema }) => schema))).toEqual(
      new Set(["copy"])
    );
  });

  test("reads the columns again from a new schema with the same root table", async () => {
    const wrapper = await mountDashboard(saved);

    await wrapper.setProps({ dashboardSchema: "twin" });
    await settle();

    expect(wrapper.text()).toContain("Column status cannot be found");
  });
});

const pivot: IDashboardPanel = {
  id: "p2",
  kind: "pivot",
  rows: [{ path: ["status"] }],
  order: "count",
  selected: { rows: [], columns: [] },
  layout: { height: 4, width: 2 },
};

const tile: IDashboardPanel = {
  id: "p3",
  kind: "count",
  path: [],
  layout: { height: 1, width: 3 },
};

const broken: IDashboardPanel = {
  ...chart,
  id: "p4",
  dimension: { path: ["nope"] },
  layout: { height: 2, width: 1 },
};

const stateOf = (panels: IDashboardPanel[], root = "Collections") =>
  JSON.stringify({ root, panels });

const EDITING_CONTROLS = [
  '[id$="-dashboard-page-root"]',
  "[data-panel-edit]",
  "[data-move-handle]",
  "[data-resize-handle]",
  "[data-resize-edge]",
  '[role="dialog"]',
];

const buttonsNamed = (wrapper: Wrapper, start: string) =>
  wrapper
    .findAll("button")
    .filter((entry) =>
      (entry.attributes("aria-label") ?? entry.text()).startsWith(start)
    );

describe("the CMS dashboard for a visitor", () => {
  test("shows each panel in its saved order and size, with no editing control", async () => {
    const panels = [chart, pivot, tile, broken];
    const wrapper = await mountDashboard(stateOf(panels), {
      isEditable: false,
    });

    for (const selector of EDITING_CONTROLS) {
      expect(document.querySelectorAll(selector), selector).toHaveLength(0);
    }
    expect(buttonsNamed(wrapper, "Add panel")).toEqual([]);
    expect(buttonsNamed(wrapper, "Remove")).toEqual([]);
    expect(wrapper.text()).toContain("Column nope cannot be found");
    expect(panelIds(wrapper)).toEqual(["p1", "p2", "p3", "p4"]);
    expect(
      wrapper.findAll("[data-panel-id]").map((panel) =>
        panel
          .classes()
          .filter((name) => name.includes("span"))
          .sort()
      )
    ).toEqual([
      ["row-span-4"],
      ["@2xl:col-span-2", "row-span-4"],
      ["@2xl:col-span-2", "@4xl:col-span-3"],
      ["row-span-2"],
    ]);
  });

  test("says on every panel which root table is missing, a count tile included", async () => {
    refusedCube = "Nope_cube";
    vi.spyOn(console, "error").mockImplementation(() => {});

    const wrapper = await mountDashboard(stateOf([chart, tile], "Nope"), {
      isEditable: false,
    });

    const message =
      "The root table Nope cannot be found, so this panel cannot load.";
    const panels = wrapper.findAll("[data-panel-id]");
    expect(panels.map((panel) => panel.text().includes(message))).toEqual([
      true,
      true,
    ]);
    expect(wrapper.text()).not.toContain("Validation error");
    expect(buttonsNamed(wrapper, "Try again")).toEqual([]);
    expect(wrapper.text()).not.toContain("Pick another root table");
  });

  test.each([
    ["no stored state", undefined],
    ["no panels", stateOf([])],
    ["only malformed panels", '{"root":"Collections","panels":[{"id":"p1"}]}'],
  ])("renders nothing with %s", async (_, state) => {
    const wrapper = await mountDashboard(state, { isEditable: false });

    expect(wrapper.find("*").exists()).toBe(false);
    expect(wrapper.text()).toBe("");
  });
});

async function mountTwo(dashboardState: string, isEditable = false) {
  const writes: unknown[][] = [];
  const component = (id: string, extra: Record<string, unknown> = {}) =>
    h(EditableDashboard, {
      id,
      mg_tableclass: "demo.Dashboards",
      schema: "demo",
      isEditable,
      dashboardState,
      onUpdateText: (...args: unknown[]) => writes.push(args),
      ...extra,
    });
  const wrapper = mount(
    defineComponent({
      render: () =>
        h("div", [
          component("Dashboards-1"),
          component("Dashboards-2", { dashboardSchema: "copy" }),
        ]),
    }),
    { attachTo: document.body }
  );
  await settle();
  return { wrapper, writes };
}

const countedWith = (schema: string, value: string) =>
  requests.filter(
    (request) => request.schema === schema && request.query.includes(value)
  );

const chips = (element: Element) =>
  [...element.querySelectorAll("button")].filter((entry) =>
    entry.getAttribute("aria-label")?.startsWith("Remove filter")
  );

const repeatedIds = () => {
  const ids = [...document.querySelectorAll("[id]")].map((el) => el.id);
  return ids.filter((id, at) => ids.indexOf(id) !== at);
};

// Modal.vue fixes these ids, and a user cannot open two modals.
const MODAL_IDS = ["modal-title", "modal-content", "backdrop"];

const REFERENCES = [
  "for",
  "aria-labelledby",
  "aria-describedby",
  "aria-controls",
];

const danglingReferences = () =>
  REFERENCES.flatMap((name) =>
    [...document.querySelectorAll(`[${name}]`)]
      .flatMap((el) => el.getAttribute(name)!.split(" "))
      .filter((id) => id && !document.getElementById(id))
      .map((id) => `${name}=${id}`)
  );

describe("two CMS dashboards on one page", () => {
  test("keeps a visitor selection to its own component and writes nothing", async () => {
    const { wrapper, writes } = await mountTwo(
      stateOf([chart, { ...tile, id: "p2" }])
    );
    const [first, second] = wrapper.findAll('[id^="Dashboards-"]');

    await first!.find('g[data-group="Completed"] path').trigger("click");
    await settle();

    expect(countedWith("demo", '"Completed"')).not.toEqual([]);
    expect(countedWith("copy", '"Completed"')).toEqual([]);
    expect(chips(first!.element)).toHaveLength(1);
    expect(chips(second!.element)).toHaveLength(0);
    expect(writes).toEqual([]);
  });

  test("starts a visitor from the saved selections again after a remount", async () => {
    const state = stateOf([{ ...chart, selected: ["Completed"] }, tile]);
    const options = { isEditable: false };
    const first = await mountDashboard(state, options);
    expect(chips(first.element.parentElement!)).toHaveLength(1);
    await clearAll(first);
    expect(chips(document.body)).toHaveLength(0);
    expect(first.emitted("updateText")).toBeUndefined();
    first.unmount();

    requests.length = 0;
    await mountDashboard(state, options);

    expect(chips(document.body)).toHaveLength(1);
    expect(countedWith("demo", '"Completed"')).not.toEqual([]);
  });

  test.each([
    ["a visitor", false],
    ["an editor", true],
  ])("repeats no element id for %s", async (_, isEditable) => {
    await mountTwo(stateOf([chart, pivot, tile, broken]), isEditable);
    for (const kind of ["chart", "pivot", "panel-p4-problem"]) {
      expect(
        document.querySelectorAll(`[id*="dashboard-${kind}-"]`).length,
        kind
      ).toBeGreaterThan(1);
    }

    expect(repeatedIds()).toEqual([]);
    expect(danglingReferences()).toEqual([]);

    if (!isEditable) return;
    document
      .querySelectorAll<HTMLElement>('[data-panel-id="p1"] [data-panel-edit]')
      .forEach((pencil) => pencil.click());
    await settle();
    expect(document.querySelectorAll('[role="dialog"]')).toHaveLength(2);
    expect(repeatedIds().filter((id) => !MODAL_IDS.includes(id))).toEqual([]);
    expect(danglingReferences()).toEqual([]);
  });
});

describe("two CMS dashboards whose counts are refused", () => {
  test("repeat no element id", async () => {
    countsFail = true;
    vi.spyOn(console, "error").mockImplementation(() => {});

    await mountTwo(stateOf([chart, pivot, tile]));

    for (const kind of ["chart", "pivot", "count"]) {
      expect(
        document.querySelectorAll(`[id*="-dashboard-${kind}-"]`).length,
        kind
      ).toBeGreaterThan(1);
    }
    expect(repeatedIds()).toEqual([]);
    expect(danglingReferences()).toEqual([]);
  });
});

const HINT = (schema: string) =>
  `This dashboard counts data in the schema ${schema}. To use another schema, select the pencil in the toolbar and fill in "dashboard schema".`;

describe("the schema hint of an empty CMS dashboard", () => {
  test.each([
    ["the schema of the page", {}, "demo"],
    ["the chosen schema", { dashboardSchema: "other" }, "other"],
  ])("names %s", async (_, extra, schema) => {
    const wrapper = await mountDashboard(undefined, extra);

    expect(wrapper.text()).toContain(HINT(schema));
  });

  test("goes away when the first panel is added", async () => {
    const wrapper = await mountDashboard(stateOf([]));
    expect(wrapper.text()).toContain(HINT("demo"));

    button("Add panel").click();
    await settle();
    [...document.querySelectorAll("label")]
      .find((entry) => entry.textContent?.trim() === "Count tile")!
      .querySelector("input")!
      .click();
    await settle();
    [
      ...document.querySelectorAll<HTMLElement>(
        '[id^="listbox-"][id$="-dashboard-panel-dimension-options"] li'
      ),
    ][0]!.click();
    await settle();
    [...document.querySelectorAll<HTMLElement>('[role="dialog"] button')]
      .find((entry) => entry.textContent?.trim() === "Add panel")!
      .click();
    await settle();

    expect(panelIds(wrapper)).toEqual(["p1"]);
    expect(wrapper.text()).not.toContain("This dashboard counts data");
  });

  test("is not shown to a visitor", async () => {
    const wrapper = await mountDashboard(saved, { isEditable: false });

    expect(wrapper.findAll("[data-panel-id]")).toHaveLength(1);
    expect(wrapper.text()).not.toContain("This dashboard counts data");
  });
});

const openLinks = (wrapper: { findAll: Wrapper["findAll"] }) =>
  wrapper.findAll("a").filter((link) => link.text() === "Open in dashboard");

const linkTarget = (wrapper: Wrapper) => {
  const [link] = openLinks(wrapper);
  const url = new URL(link!.attributes("href")!, "http://localhost");
  return {
    path: url.pathname,
    state: decodeState(Object.fromEntries(url.searchParams)),
  };
};

describe("the link from a CMS dashboard to the full dashboard", () => {
  test("carries the root and panels, with what the visitor selects and clears", async () => {
    const wrapper = await mountDashboard(stateOf([chart, tile]), {
      isEditable: false,
    });
    const state = (selected: string[]) => ({
      root: "Collections",
      panels: [{ ...chart, selected }, tile],
      dashboard: null,
    });
    expect(linkTarget(wrapper).state).toEqual(state([]));

    await select(wrapper, "Completed");
    expect(linkTarget(wrapper).state).toEqual(state(["Completed"]));

    await clearAll(wrapper);
    expect(linkTarget(wrapper).state).toEqual(state([]));
  });

  test.each([
    ["the schema of the page", {}, "/demo/dashboard"],
    ["the chosen schema", { dashboardSchema: "copy" }, "/copy/dashboard"],
  ])("opens %s", async (_, extra, path) => {
    const wrapper = await mountDashboard(saved, {
      isEditable: false,
      ...extra,
    });

    expect(linkTarget(wrapper).path).toBe(path);
  });

  test("is not offered to an editor", async () => {
    const wrapper = await mountDashboard(saved);

    expect(panelIds(wrapper)).toEqual(["p1"]);
    expect(openLinks(wrapper)).toEqual([]);
  });
});

const pageWith = (component: Record<string, unknown>) =>
  ({
    mg_tableclass: "cms.Configurable pages",
    name: "Home",
    blockOrder: [
      {
        id: "section-order",
        order: 0,
        block: {
          mg_tableclass: "cms.Sections",
          id: "section",
          componentOrder: [
            {
              id: "dashboard-order",
              order: 0,
              component: {
                mg_tableclass: "cms.Dashboards",
                id: "Dashboards-1",
                ...component,
              },
            },
            {
              id: "paragraph-order",
              order: 1,
              component: {
                mg_tableclass: "cms.Paragraphs",
                id: "neighbour",
                text: "The neighbour still renders",
              },
            },
          ],
        },
      },
    ],
  } as never);

describe("a CMS dashboard with data the visitor cannot read", () => {
  beforeEach(() => {
    vi.spyOn(console, "error").mockImplementation(() => {});
  });

  test("shows a refused query in its own panel only", async () => {
    refusedCube = "status";

    const wrapper = await mountDashboard(stateOf([chart, tile]), {
      isEditable: false,
    });

    const panel = (id: string) => wrapper.find(`[data-panel-id="${id}"]`);
    expect(panel("p1").text()).toContain(UNDEFINED_CUBE);
    expect(panel("p3").text()).not.toContain("Validation error");
    expect(panel("p3").find("a span").text()).toMatch(/^[1-9]\d*$/);
  });

  test("says so where the tables are refused, and leaves the rest of the page", async () => {
    const wrapper = mount(ConfigurablePage, {
      props: {
        content: pageWith({
          dashboardSchema: "hidden",
          dashboardState: stateOf([chart, tile]),
        }),
        metadata: [],
        schema: "demo",
        isEditable: false,
        route: {},
      },
      attachTo: document.body,
    });
    await settle();

    const problem = `Could not load the table Collections. ${UNREADABLE}`;
    expect(wrapper.text()).toContain("The neighbour still renders");
    const messages = wrapper
      .find("#Dashboards-1")
      .findAll('[id$="-state-context"]')
      .map((label) => label.element.parentElement!.textContent!)
      .map((text) => text.replace("error", "").trim());
    expect(messages).toEqual([
      "Could not load the tables of hidden.",
      problem,
      problem,
    ]);
  });
});

const pageProps = (component: Record<string, unknown>) => ({
  component: {
    id: "Dashboards-1",
    mg_tableclass: "cms0265.Dashboards",
    ...component,
  } as never,
  orderId: "order-1",
  componentType: "Component",
  mg_tableclass: "cms0265.Dashboards",
  metadata: [dashboardsTable as never],
  isEditable: true,
  parent: "Sections-1",
  page: "Home",
});

const button = (label: string) =>
  [...document.querySelectorAll("button")].find(
    (entry) => entry.textContent?.trim() === label
  )!;

describe("a Dashboard component on a CMS page", () => {
  test("is written to the Dashboards table in the dashboardState field", async () => {
    const wrapper = mount(PageComponent, {
      props: pageProps({}),
      attachTo: document.body,
    });
    await settle();

    [
      ...document.querySelectorAll<HTMLElement>(
        '[id$="-dashboard-page-root-options"] li'
      ),
    ]
      .find((entry) => entry.textContent?.trim() === "Collections")!
      .click();
    await new Promise((done) => setTimeout(done, 1100));
    await settle();

    const writes = requests.filter(({ query }) => query.startsWith("mutation"));
    expect(writes).toHaveLength(1);
    expect(writes[0]!.query).toContain("$value:[DashboardsInput]");
    expect(writes[0]!.query).toContain("update(Dashboards:$value)");
    expect(writes[0]!.variables).toEqual({
      value: [
        {
          id: "Dashboards-1",
          dashboardState: JSON.stringify({ root: "Collections", panels: [] }),
        },
      ],
    });
    expect(wrapper.emitted("updatePage")).toHaveLength(1);
  });

  const mountMovable = async () => {
    const wrapper = mount(PageComponent, {
      props: { ...pageProps({}), order: 1 },
      attachTo: document.body,
      global: {
        stubs: {
          VMenu: {
            inheritAttrs: false,
            template: `<slot /><slot name="popper" />`,
          },
        },
      },
    });
    await settle();
    return wrapper;
  };

  const chooseCollections = () =>
    [
      ...document.querySelectorAll<HTMLElement>(
        '[id$="-dashboard-page-root-options"] li'
      ),
    ]
      .find((entry) => entry.textContent?.trim() === "Collections")!
      .click();

  const moveUp = async () => {
    button("move up").click();
    await new Promise((done) => setTimeout(done, 100));
    await settle();
  };

  test("finishes a pending write before it moves the component", async () => {
    await mountMovable();
    chooseCollections();
    await settle();

    await moveUp();

    expect(writeLog.slice(0, 3)).toEqual([
      "start Dashboards",
      "end Dashboards",
      "start ComponentOrders",
    ]);
  });

  test("moves at once when no write is pending", async () => {
    const wrapper = await mountMovable();

    await moveUp();

    expect(writeLog).toEqual(["start ComponentOrders", "end ComponentOrders"]);
    expect(wrapper.emitted("updatePage")).toHaveLength(1);
  });

  test("still moves the component when the pending write fails", async () => {
    dashboardWriteFails = true;
    await mountMovable();
    chooseCollections();
    await settle();

    await moveUp();

    expect(writeLog).toEqual([
      "start Dashboards",
      "start ComponentOrders",
      "end ComponentOrders",
    ]);
  });

  test("saves the edit form without showing or writing the state", async () => {
    const wrapper = await mountSuspended(PageComponent, {
      props: pageProps({ dashboardSchema: "demo", dashboardState: saved }),
      attachTo: document.body,
      global: {
        stubs: {
          VMenu: {
            inheritAttrs: false,
            template: `<slot /><slot name="popper" />`,
          },
        },
      },
    });
    await settle();
    button("edit").click();
    await settle();

    expect(document.body.textContent).toContain("dashboard schema");
    expect(document.body.textContent).not.toContain("dashboard state");

    button("Save").click();
    await settle();

    const writes = requests.filter(({ query }) => query.startsWith("mutation"));
    expect(writes.map(({ variables }) => variables)).toEqual([
      {
        value: [
          {
            id: "Dashboards-1",
            mg_tableclass: "cms0265.Dashboards",
            dashboardSchema: "demo",
            inBlock: null,
            mg_draft: false,
          },
        ],
      },
    ]);
  });

  test("is inserted as a Dashboards row without a schema or a state", async () => {
    const known = await createComponentType(
      "Dashboards",
      "demo",
      "Dashboards-2"
    );

    expect(known).toBe(true);
    expect(requests).toHaveLength(1);
    expect(requests[0]!.query).toContain("insert(Dashboards:");
    expect(requests[0]!.variables).toEqual({
      element: [{ id: "Dashboards-2" }],
    });
  });
});
