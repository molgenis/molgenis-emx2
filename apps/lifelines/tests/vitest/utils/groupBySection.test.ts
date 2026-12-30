import { describe, expect, it } from "vitest";
import { groupBySection } from "../../../app/utils/groupBySection";

describe("groupBySection", () => {
  it("lists a subsection in every section it belongs to", () => {
    const lifestyle = { name: "Lifestyle" };
    const health = { name: "Mental health" };
    const subsections = [
      { name: "Smoking", sections: [lifestyle] },
      { name: "Stress", sections: [lifestyle, health] },
    ];

    expect(groupBySection([lifestyle, health], subsections)).toEqual([
      { name: "Lifestyle", subsections: ["Smoking", "Stress"] },
      { name: "Mental health", subsections: ["Stress"] },
    ]);
  });
});
