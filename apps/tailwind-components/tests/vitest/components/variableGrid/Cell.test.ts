import { mount } from "@vue/test-utils";
import { describe, expect, it } from "vitest";
import Cell from "../../../../app/components/variableGrid/Cell.vue";
import type { Count } from "../../../../types/variableGrid";

const mountCell = (props: {
  count?: Count;
  loading?: boolean;
  selected?: boolean;
  threshold?: number;
}) =>
  mount(Cell, {
    props: { label: "BMI at 1A", selected: false, loading: false, ...props },
  });

describe("variable grid cell", () => {
  it("shows the number and a checkbox for a count", () => {
    const cell = mountCell({ count: { kind: "count", n: 1234 } });
    expect(cell.text()).toContain("1,234");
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

  it("shows a muted 0 and no checkbox without data, keeping the checkbox space", () => {
    const cell = mountCell({ count: { kind: "noData" } });
    expect(cell.find("[aria-hidden=true]:not(.h-5)").text()).toBe("0");
    expect(cell.find(".opacity-70").exists()).toBe(true);
    expect(cell.find("span.h-5.w-5").exists()).toBe(true);
    expect(cell.find('input[type="checkbox"]').exists()).toBe(false);
    expect(cell.attributes("aria-selected")).toBeUndefined();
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

  it("Ctrl+Space and Shift+Space do not toggle the cell", async () => {
    const cell = mountCell({ count: { kind: "count", n: 1 } });
    await cell.trigger("keydown", { key: " ", ctrlKey: true });
    await cell.trigger("keydown", { key: " ", shiftKey: true });
    expect(cell.emitted("toggle")).toBeUndefined();
  });

  it("is at least 24 px, so the click target is not the small box", () => {
    const cell = mountCell({ count: { kind: "count", n: 1 } });
    expect(cell.classes()).toEqual(
      expect.arrayContaining(["min-h-6", "min-w-6"])
    );
  });
});
