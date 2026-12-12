import { describe, it, expect } from "vitest";
import { mount } from "@vue/test-utils";
import SelectionSummary from "../../../../app/components/variableGrid/SelectionSummary.vue";
import { cellKey } from "../../../../app/utils/variableGrid/cellKey";
import type { IGridVariable } from "../../../../types/variableGrid";

const variables: IGridVariable[] = Array.from({ length: 12 }, (_, i) => ({
  table: { name: "T" },
  name: `v${i}`,
  label: `Variable ${i}`,
}));
const events = ["e1", "e2"];

function mountSummary(count: number, limit = 5) {
  const selection = new Set(
    variables.slice(0, count).map((v) =>
      cellKey({
        variable: { table: "T", name: v.name },
        collectionEvent: "e1",
      })
    )
  );
  return mount(SelectionSummary, {
    props: { selection, variables, collectionEvents: events, limit },
  });
}
const chips = (w: ReturnType<typeof mountSummary>, list: string) =>
  w.findAll(`[data-list="${list}"] li`).map((li) => li.text());

describe("SelectionSummary", () => {
  it("shows the counts and a chip per variable and per collection event", () => {
    const w = mountSummary(3);
    expect(w.text()).toContain("Selected 3 variables from 1 collection event");
    expect(chips(w, "variables")).toEqual([
      "Variable 0",
      "Variable 1",
      "Variable 2",
    ]);
    expect(chips(w, "events")).toEqual(["e1"]);
  });

  it("truncates a long list with +N more, which expands and collapses", async () => {
    const w = mountSummary(8);
    expect(chips(w, "variables")).toHaveLength(5 + 1);
    const more = w.find("[data-list='variables'] button");
    expect(more.text()).toBe("+3 more");
    expect(more.attributes("aria-expanded")).toBe("false");
    await more.trigger("click");
    expect(chips(w, "variables")).toHaveLength(8 + 1);
    const less = w.find("[data-list='variables'] button");
    expect(less.attributes("aria-expanded")).toBe("true");
    expect(less.text()).toBe("Show fewer");
  });

  it("shows no more button when the list fits", () => {
    expect(
      mountSummary(5).find("[data-list='variables'] button").exists()
    ).toBe(false);
  });

  it("says nothing is selected for an empty selection", () => {
    expect(mountSummary(0).text()).toContain("Nothing selected");
  });
});
