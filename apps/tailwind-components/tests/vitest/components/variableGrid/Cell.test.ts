import { mount } from "@vue/test-utils";
import { describe, expect, it } from "vitest";
import Cell from "../../../../app/components/variableGrid/Cell.vue";
import type { Count } from "../../../../types/variableGrid";

const mountCell = (props: {
  count?: Count;
  loading?: boolean;
  selected?: boolean;
  threshold?: number;
  selectionStyle?: "checkbox" | "cell";
}) =>
  mount(Cell, {
    props: { label: "BMI at 1A", selected: false, loading: false, ...props },
  });

describe("variable grid cell", () => {
  it("shows the number and a checkbox for a count", () => {
    const cell = mountCell({ count: { kind: "count", n: 1234 } });
    expect(cell.text()).toContain("1234");
    expect(cell.find(".sr-only").text()).toBe("BMI at 1A");
    expect(cell.find('input[type="checkbox"]').attributes("aria-hidden")).toBe(
      "true"
    );
  });

  it("shows <threshold and a checkbox when below threshold", () => {
    const cell = mountCell({ count: { kind: "belowThreshold" } });
    expect(cell.text()).toContain("<threshold");
    expect(cell.find('input[type="checkbox"]').exists()).toBe(true);
  });

  it("shows <15 with an accessible 'fewer than 15' when the threshold is known", () => {
    const cell = mountCell({
      count: { kind: "belowThreshold" },
      threshold: 15,
    });
    expect(cell.find('span[aria-hidden="true"]').text()).toBe("<15");
    expect(cell.findAll(".sr-only").map((s) => s.text())).toContain(
      "fewer than 15"
    );
  });

  it("marks selection on cells with data only", () => {
    expect(
      mountCell({ count: { kind: "count", n: 1 }, selected: true }).attributes(
        "aria-selected"
      )
    ).toBe("true");
    expect(
      mountCell({ count: { kind: "noData" } }).attributes("aria-selected")
    ).toBeUndefined();
  });

  it("emits a toggle on space when it has data and not otherwise", async () => {
    const withData = mountCell({ count: { kind: "count", n: 1 } });
    await withData.trigger("keydown", { key: " " });
    expect(withData.emitted("toggle")).toHaveLength(1);
    const empty = mountCell({ count: { kind: "noData" } });
    await empty.trigger("keydown", { key: " " });
    expect(empty.emitted("toggle")).toBeUndefined();
  });

  it("shows nothing and no checkbox without data", () => {
    const cell = mountCell({ count: { kind: "noData" } });
    expect(cell.text()).toBe("");
    expect(cell.find('input[type="checkbox"]').exists()).toBe(false);
  });

  it("shows a loading state and no checkbox while the count runs", () => {
    const cell = mountCell({ loading: true });
    expect(cell.text()).toBe("Loading");
    expect(cell.find('input[type="checkbox"]').exists()).toBe(false);
  });

  it("reflects the selection on the checkbox and emits a toggle on click", async () => {
    const cell = mountCell({ count: { kind: "count", n: 5 }, selected: true });
    const box = cell.find('input[type="checkbox"]');
    expect((box.element as HTMLInputElement).checked).toBe(true);
    await cell.trigger("click");
    expect(cell.emitted("toggle")).toHaveLength(1);
  });

  it("in cell style the cell is the target: no checkbox, click and space toggle, count readable", async () => {
    const cell = mountCell({
      count: { kind: "count", n: 1234 },
      selected: true,
      selectionStyle: "cell",
    });
    expect(cell.find("input").exists()).toBe(false);
    expect(cell.text()).toContain("1234");
    expect(cell.text()).toContain("BMI at 1A");
    expect(cell.attributes("aria-selected")).toBe("true");
    await cell.trigger("click");
    await cell.trigger("keydown", { key: " " });
    expect(cell.emitted("toggle")).toHaveLength(2);
  });

  it.each(["checkbox", "cell"] as const)(
    "in %s style Ctrl+Space and Shift+Space do not toggle the cell",
    async (selectionStyle) => {
      const cell = mountCell({
        count: { kind: "count", n: 1 },
        selectionStyle,
      });
      await cell.trigger("keydown", { key: " ", ctrlKey: true });
      await cell.trigger("keydown", { key: " ", shiftKey: true });
      expect(cell.emitted("toggle")).toBeUndefined();
    }
  );

  it.each(["checkbox", "cell"] as const)(
    "in %s style the whole cell is at least 24 px, so the click target is not the small box",
    (selectionStyle) => {
      const cell = mountCell({
        count: { kind: "count", n: 1 },
        selectionStyle,
      });
      expect(cell.classes()).toEqual(
        expect.arrayContaining(["min-h-6", "min-w-6"])
      );
    }
  );

  it("in cell style an unselected cell is outlined and a selected one has tint, check and no primary fill", () => {
    const off = mountCell({
      count: { kind: "count", n: 1 },
      selectionStyle: "cell",
    });
    const on = mountCell({
      count: { kind: "count", n: 1 },
      selected: true,
      selectionStyle: "cell",
    });
    expect(off.find(".border-current").exists()).toBe(true);
    expect(off.findComponent({ name: "BaseIcon" }).exists()).toBe(false);
    expect(on.findComponent({ name: "BaseIcon" }).exists()).toBe(true);
    expect(on.find(".bg-hover").exists()).toBe(true);
    expect(on.html()).not.toContain("button-primary");
    expect(on.classes()).toContain("text-table-row");
  });

  it("in cell style a cell without data does not toggle", async () => {
    const cell = mountCell({
      count: { kind: "noData" },
      selectionStyle: "cell",
    });
    await cell.trigger("click");
    expect(cell.emitted("toggle")).toBeUndefined();
  });
});
