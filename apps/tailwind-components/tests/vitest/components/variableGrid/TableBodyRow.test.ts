import { mount } from "@vue/test-utils";
import { describe, expect, it } from "vitest";
import TableBodyRow from "../../../../app/components/variableGrid/TableBodyRow.vue";
import type { Count } from "../../../../types/variableGrid";

const mountRow = (
  count: Count | undefined,
  extra: { pending?: boolean; mask?: string; threshold?: number } = {}
) =>
  mount(TableBodyRow, {
    props: {
      variable: {
        table: { name: "T" },
        name: "bmi",
        label: "BMI",
        keywords: [],
      },
      depth: 0,
      rowIndex: 0,
      events: ["1A"],
      counts: count ? new Map([["1A", count]]) : undefined,
      pending: false,
      mask: "0",
      checked: false,
      indeterminate: false,
      disabled: false,
      ...extra,
    },
    global: { stubs: { InputCheckbox: false } },
  });
const cell = (count: Count | undefined, extra = {}) =>
  mountRow(count, extra).find('td[role="gridcell"]');

describe("grid cell", () => {
  it("shows the number and a checkbox for a count", () => {
    const td = cell({ kind: "count", n: 1234 });
    expect(td.text()).toContain("1.2k");
    expect(td.attributes("title")).toBe(
      "Add bmi at 1A to the cart (1,234 participants)"
    );
    expect(td.find(".sr-only").text()).toBe("BMI (bmi) at 1A: 1,234");
    expect(td.find('input[type="checkbox"]').exists()).toBe(true);
  });

  it("says in the tooltip that a ticked cell leaves the cart on click", () => {
    const td = cell({ kind: "count", n: 20 }, { mask: "1" });
    expect(td.attributes("title")).toBe("Remove bmi at 1A from the cart");
    expect(cell({ kind: "noData" }).attributes("title")).toBeUndefined();
  });

  it("shows <threshold, or <15 with an accessible label when the threshold is known", () => {
    expect(cell({ kind: "belowThreshold" }).text()).toContain("<threshold");
    const td = cell({ kind: "belowThreshold" }, { threshold: 15 });
    expect(td.find('span[aria-hidden="true"]').text()).toBe("<15");
    expect(td.text()).toContain("fewer than 15");
  });

  it("shows a muted 0 and no checkbox without data, keeping the checkbox space", () => {
    const td = cell({ kind: "noData" });
    expect(td.find(".opacity-40").text()).toContain("0");
    expect(td.find("span.h-4.w-4").exists()).toBe(true);
    expect(td.find('input[type="checkbox"]').exists()).toBe(false);
    expect(td.attributes("aria-selected")).toBeUndefined();
  });

  it("shows a loading state while the count runs", () => {
    const td = cell({ kind: "count", n: 1 }, { pending: true });
    expect(td.text()).toBe("Loading");
    expect(td.find('input[type="checkbox"]').exists()).toBe(false);
  });

  it("marks true, false and mixed selection on cells with data", () => {
    const count: Count = { kind: "count", n: 1 };
    expect(cell(count, { mask: "1" }).attributes("aria-selected")).toBe("true");
    expect(cell(count, { mask: "0" }).attributes("aria-selected")).toBe(
      "false"
    );
    expect(cell(count, { mask: "2" }).attributes("aria-selected")).toBe(
      "mixed"
    );
  });

  it("toggles on click and plain space, only when it has data", async () => {
    const row = mountRow({ kind: "count", n: 1 });
    const td = row.find('td[role="gridcell"]');
    await td.trigger("click");
    await td.trigger("keydown", { key: " " });
    await td.trigger("keydown", { key: " ", ctrlKey: true });
    expect(row.emitted("toggleCell")).toEqual([["1A"], ["1A"]]);
    const empty = mountRow({ kind: "noData" });
    await empty.find('td[role="gridcell"]').trigger("click");
    expect(empty.emitted("toggleCell")).toBeUndefined();
  });
});

describe("parent variable row", () => {
  const mountParent = (collapsed: boolean, size = 3) =>
    mount(TableBodyRow, {
      props: {
        parent: {
          name: "blood_pressure",
          label: "Blood pressure",
          size,
          collapsed,
        },
        depth: 0,
        rowIndex: 0,
        events: ["1A"],
        pending: false,
        mask: "0",
        checked: false,
        indeterminate: false,
        disabled: false,
      },
      global: { stubs: { InputCheckbox: false } },
    });

  it("shows the label, then the name, and a compact toggle with the count", () => {
    const row = mountParent(true);
    const th = row.find("th");
    expect(th.text()).toContain("Blood pressure");
    expect(th.text()).toContain("blood_pressure");
    const toggle = th.find("button[aria-expanded]");
    expect(toggle.text()).toBe("3");
    expect(toggle.attributes("title")).toBe("3 subvariables");
    expect(toggle.attributes("aria-label")).toBe(
      "Show 3 subvariables of Blood pressure"
    );
    expect(toggle.attributes("aria-expanded")).toBe("false");
  });

  it("says Hide when open, emits toggleParent, and never puts the toggle inside the label button", async () => {
    const row = mountParent(false, 1);
    const toggle = row.find("button[aria-expanded]");
    expect(toggle.attributes("aria-label")).toBe(
      "Hide 1 subvariable of Blood pressure"
    );
    await toggle.trigger("click");
    expect(row.emitted("toggleParent")).toEqual([[]]);
    const label = row
      .findAll("button")
      .find((b) => b.text() === "Blood pressure")!;
    expect(label.find("button").exists()).toBe(false);
    await label.trigger("click");
    expect(row.emitted("parentClick")).toEqual([[]]);
  });
});
