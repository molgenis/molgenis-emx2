import { describe, expect, it } from "vitest";
import {
  barsBox,
  snapToRows,
  stickyBaseline,
} from "../../../../app/utils/dashboard/barScroll";

describe("barsBox", () => {
  it("clamps the bar area to the room and scrolls when the bars need more", () => {
    expect(barsBox(386, 200, 9)).toEqual({
      height: 200,
      chart: 386,
      scrolls: true,
    });
  });

  it("fills the room with the bars, up to a set row height, so no empty band is left above the Total row", () => {
    expect(barsBox(160, 254, 3)).toEqual({
      height: 242,
      chart: 242,
      scrolls: false,
    });
    expect(barsBox(160, 254, 1)).toEqual({
      height: 160,
      chart: 160,
      scrolls: false,
    });
    expect(barsBox(160, 254, 6)).toEqual({
      height: 254,
      chart: 254,
      scrolls: false,
    });
  });

  it("gives the bars exactly their natural height once it equals the room", () => {
    expect(barsBox(386, 386, 9)).toEqual({
      height: 386,
      chart: 386,
      scrolls: false,
    });
  });

  it("uses the natural height before the room is measured", () => {
    expect(barsBox(386, 0, 9)).toEqual({
      height: 386,
      chart: 386,
      scrolls: false,
    });
  });
});

describe("stickyBaseline", () => {
  const chart = {
    viewport: 200,
    scale: 1,
    topMargin: 8,
    bottomMargin: 25,
    baseline: 353,
  };

  it("holds the axis at the bottom of the visible area while the bars scroll", () => {
    expect(stickyBaseline({ ...chart, scrollTop: 0 })).toBe(167);
    expect(stickyBaseline({ ...chart, scrollTop: 50 })).toBe(217);
  });

  it("puts the axis on the baseline at the end of the scroll, where the last row ends above it, and never below it", () => {
    expect(stickyBaseline({ ...chart, scrollTop: 186 })).toBe(353);
    expect(stickyBaseline({ ...chart, scrollTop: 400 })).toBe(353);
  });

  it("follows the svg scale", () => {
    expect(
      stickyBaseline({ ...chart, viewport: 100, scale: 0.5, scrollTop: 0 })
    ).toBe(167);
  });
});

describe("snapToRows", () => {
  const ends = [36, 72, 108, 144];

  it("cuts the scroll view at the end of the last row that fits whole, so no row shows cut off above the axis", () => {
    expect(snapToRows(110, ends)).toBe(108);
    expect(snapToRows(108, ends)).toBe(108);
    expect(snapToRows(107, ends)).toBe(72);
  });

  it("shows no row when none fits", () => {
    expect(snapToRows(20, ends)).toBe(0);
  });
});
