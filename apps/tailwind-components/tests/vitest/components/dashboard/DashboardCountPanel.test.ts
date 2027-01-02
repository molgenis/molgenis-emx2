import { flushPromises, mount, type VueWrapper } from "@vue/test-utils";
import { afterEach, describe, expect, it, vi } from "vitest";
import DashboardCountPanel from "../../../../app/components/dashboard/DashboardCountPanel.vue";
import type { IDashboardPanel } from "../../../../types/dashboard";

type CountPanel = Extract<IDashboardPanel, { kind: "count" }>;
type QueryFn = (query: string, signal: AbortSignal) => Promise<unknown>;

const panel = (path: string[]): CountPanel => ({
  id: "p1",
  kind: "count",
  layout: { height: 2, width: 1 },
  path,
});

const mounted: VueWrapper[] = [];

function mountTile(
  query: QueryFn,
  over: Record<string, unknown> = {}
): VueWrapper {
  const wrapper = mount(DashboardCountPanel, {
    props: {
      root: "Collections",
      panel: panel(["subpopulations"]),
      query,
      label: "Subpopulations",
      href: "/catalogue-demo/Subpopulations",
      ...over,
    },
    attachTo: document.body,
    slots: { actions: '<button type="button">Menu</button>' },
  });
  mounted.push(wrapper);
  return wrapper;
}

const settle = async () => {
  for (let i = 0; i < 4; i++) await flushPromises();
};

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount());
  document.body.innerHTML = "";
  vi.restoreAllMocks();
});

describe("DashboardCountPanel", () => {
  it("asks for the count along its path and shows it as a link that opens the table", async () => {
    const query = vi.fn<QueryFn>(async () => ({
      Collections_groupBy: [{ subpopulations: { _count: 64 } }],
    }));
    const wrapper = mountTile(query);
    await settle();
    expect(query).toHaveBeenCalledTimes(1);
    expect(query.mock.calls[0]![0]).toBe(
      "{Collections_groupBy{subpopulations{_count}}}"
    );
    const link = wrapper.get("a");
    expect(link.attributes("href")).toBe("/catalogue-demo/Subpopulations");
    expect(link.text()).toContain("64");
    expect(link.text()).toContain("Subpopulations");
    expect(wrapper.get("section").attributes("aria-labelledby")).toBe(
      wrapper.get("h3").attributes("id")
    );
    expect(wrapper.get("h3").text()).toBe("Subpopulations");
  });

  it("has no logo in the background", async () => {
    const wrapper = mountTile(
      vi.fn<QueryFn>(async () => ({
        Collections_groupBy: [{ subpopulations: { _count: 64 } }],
      }))
    );
    await settle();
    expect(wrapper.find("[data-watermark]").exists()).toBe(false);
  });

  it("lets a long title wrap onto more lines instead of cutting it", async () => {
    const wrapper = mountTile(async () => ({
      Collections_groupBy: [{ subpopulations: { _count: 64 } }],
    }));
    await settle();
    expect(wrapper.get("h3").classes()).not.toContain("truncate");
  });

  it("counts the roots on the root, within the cohort filter", async () => {
    const query = vi.fn<QueryFn>(async () => ({
      Collections_groupBy: [{ _count: 12 }],
    }));
    const wrapper = mountTile(query, {
      panel: panel([]),
      label: "Collections",
      filter: { status: { name: { equals: "Active" } } },
    });
    await settle();
    expect(query.mock.calls[0]![0]).toBe(
      '{Collections_groupBy(filter:{status:{name:{equals:"Active"}}}){_count}}'
    );
    expect(wrapper.get("a").text()).toContain("12");
  });

  it("asks again when the cohort filter changes, and keeps the actions slot in the header, outside the link", async () => {
    const query = vi.fn<QueryFn>(async (text) => ({
      Collections_groupBy: [
        { subpopulations: { _count: text.includes("Active") ? 7 : 64 } },
      ],
    }));
    const wrapper = mountTile(query);
    await settle();
    await wrapper.setProps({
      filter: { status: { name: { equals: "Active" } } },
    });
    await settle();
    expect(query).toHaveBeenCalledTimes(2);
    expect(wrapper.get("a").text()).toContain("7");
    expect(wrapper.get("header").text()).toContain("Menu");
    expect(wrapper.get("a").text()).not.toContain("Menu");
  });

  it("shows the failure and asks again on Try again", async () => {
    vi.spyOn(console, "error").mockImplementation(() => {});
    const query = vi
      .fn<QueryFn>()
      .mockRejectedValueOnce(new Error("The server said no"))
      .mockResolvedValueOnce({
        Collections_groupBy: [{ subpopulations: { _count: 3 } }],
      });
    const wrapper = mountTile(query);
    await settle();
    expect(wrapper.get("[role=alert]").text()).toContain("The server said no");
    expect(wrapper.find("a").exists()).toBe(false);
    await wrapper
      .findAll("button")
      .find((button) => button.text() === "Try again")!
      .trigger("click");
    await settle();
    expect(wrapper.get("a").text()).toContain("3");
  });
});

describe("DashboardCountPanel link to the explorer", () => {
  const filtered = {
    kind: "filtered",
    params: { design: "Longitudinal", countries: "Netherlands|Belgium" },
    withChildren: {
      design: { _match_any_including_children: ["Longitudinal"] },
    },
  };
  const counts = (exact: number, withChildren: number): QueryFn =>
    vi.fn<QueryFn>(async (text) => ({
      Collections_groupBy: [
        {
          _count: text.includes("_match_any_including_children")
            ? withChildren
            : exact,
        },
      ],
    }));
  const rootTile = (query: QueryFn, explorer: unknown) =>
    mountTile(query, {
      panel: panel([]),
      label: "Collections",
      href: "/catalogue-demo/Collections",
      filter: { design: { name: { equals: "Longitudinal" } } },
      explorer,
    });

  it("links the selection when the count with children equals the exact count", async () => {
    const query = counts(39, 39);
    const wrapper = rootTile(query, filtered);
    await settle();
    const link = wrapper.get("a");
    const url = new URL(link.attributes("href")!, "http://x");
    expect(url.pathname).toBe("/catalogue-demo/Collections");
    expect(Object.fromEntries(url.searchParams)).toEqual(filtered.params);
    expect(link.text()).toContain("39");
    expect(link.text()).not.toContain("all rows");
  });

  it("links all rows and says so when a selected term has children that change the count", async () => {
    const wrapper = rootTile(counts(39, 45), filtered);
    await settle();
    const link = wrapper.get("a");
    expect(link.attributes("href")).toBe("/catalogue-demo/Collections");
    expect(link.text()).toContain("all rows");
  });

  it.each([
    [
      "a selection the explorer URL cannot hold",
      { kind: "inexpressible" },
      true,
    ],
    ["no selection", { kind: "all" }, false],
  ])(
    "links all rows for %s, and only claims it when there is a selection",
    async (_, explorer, claims) => {
      const query = counts(39, 39);
      const wrapper = rootTile(query, explorer);
      await settle();
      expect(query).toHaveBeenCalledTimes(1);
      const link = wrapper.get("a");
      expect(link.attributes("href")).toBe("/catalogue-demo/Collections");
      expect(link.text().includes("all rows")).toBe(claims);
    }
  );

  it("opens all rows from a tile on a linked table, and says so when a selection exists", async () => {
    const query = counts(39, 39);
    const wrapper = mountTile(query, { explorer: filtered });
    await settle();
    expect(query).toHaveBeenCalledTimes(1);
    const link = wrapper.get("a");
    expect(link.attributes("href")).toBe("/catalogue-demo/Subpopulations");
    expect(link.text()).toContain("all rows");
  });

  it("keeps the link of the selection it counted while the count for a new selection loads", async () => {
    const releases: (() => void)[] = [];
    let hold = false;
    const query: QueryFn = async (text) => {
      if (hold) await new Promise<void>((done) => releases.push(done));
      return {
        Collections_groupBy: [
          {
            _count: text.includes("_match_any_including_children") ? 39 : 39,
          },
        ],
      };
    };
    const wrapper = rootTile(query, filtered);
    await settle();
    const before = wrapper.get("a").attributes("href");
    expect(before).toContain("design=Longitudinal");
    hold = true;
    await wrapper.setProps({
      explorer: {
        ...filtered,
        params: { ...filtered.params, countries: "Europe" },
      },
    });
    await settle();
    expect(wrapper.get("a").attributes("href")).toBe(before);
    releases.forEach((release) => release());
    await settle();
    expect(wrapper.get("a").attributes("href")).toContain("countries=Europe");
  });
});
