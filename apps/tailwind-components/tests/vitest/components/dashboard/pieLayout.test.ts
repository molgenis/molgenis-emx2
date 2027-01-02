import { describe, expect, it } from "vitest";
import { pieLayout } from "../../../../app/components/dashboard/pieLayout";

const room = { areaRoom: 214, chrome: 30, widthCap: 400 };

describe("pieLayout", () => {
  it("gives the legend the room it needs first, and the pie what is left", () => {
    expect(pieLayout({ ...room, legend: 60 })).toEqual({
      pieHeight: 124,
      legendMax: 88,
    });
  });

  it("shrinks the pie to its minimum before the legend scrolls", () => {
    expect(pieLayout({ ...room, legend: 88 })).toEqual({
      pieHeight: 96,
      legendMax: 88,
    });
  });

  it("caps the legend at what is left of the room once the pie is at its minimum, so it scrolls", () => {
    expect(pieLayout({ ...room, legend: 200 })).toEqual({
      pieHeight: 96,
      legendMax: 88,
    });
  });

  it("keeps at least two legend rows on a very short panel, and never makes the pie wider than its slot", () => {
    expect(pieLayout({ ...room, areaRoom: 100, legend: 200 }).legendMax).toBe(
      48
    );
    expect(pieLayout({ ...room, widthCap: 150, legend: 0 }).pieHeight).toBe(
      150
    );
  });
});
