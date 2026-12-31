import { mount } from "@vue/test-utils";
import { describe, expect, it } from "vitest";
import VariableGridRow from "../../../app/components/VariableGridRow.vue";

function mountRow(selectedIds?: number[]) {
  return mount(VariableGridRow, {
    props: {
      row: { id: 7, name: "SMOKING_1", counts: { 1: 300, 3: 0 } },
      assessments: [
        { id: 1, name: "1a" },
        { id: 2, name: "1b" },
        { id: 3, name: "1c" },
      ],
      selectedIds,
    },
  });
}

describe("VariableGridRow", () => {
  it("toggles one cell, or all measured cells of the row", async () => {
    const wrapper = mountRow();
    const [all, first, ...others] = wrapper.findAll("button");
    expect(others).toHaveLength(1);

    await first!.trigger("click");
    await all!.trigger("click");

    expect(wrapper.emitted("toggle")).toEqual([
      [[{ variableId: 7, assessmentId: 1 }]],
      [
        [
          { variableId: 7, assessmentId: 1 },
          { variableId: 7, assessmentId: 3 },
        ],
      ],
    ]);
  });

  it("shows the row as selected once all measured cells are", () => {
    const pressed = (selectedIds: number[]) =>
      mountRow(selectedIds)
        .findAll("button")
        .map((button) => button.attributes("aria-pressed"));

    expect(pressed([1])).toEqual(["false", "true", "false"]);
    expect(pressed([1, 3])).toEqual(["true", "true", "true"]);
  });
});
