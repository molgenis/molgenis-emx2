import { describe, expect, it } from "vitest";
import {
  clampScroll,
  revealScroll,
  wheelShift,
} from "../../../../app/utils/variableGrid/horizontalScroll";

describe("clampScroll", () => {
  it.each([
    ["inside the range", 120, 500, 120],
    ["below zero", -30, 500, 0],
    ["past the end", 900, 500, 500],
    ["nothing to scroll", 40, 0, 0],
  ])("%s", (_case, wanted, max, expected) => {
    expect(clampScroll(wanted, max)).toBe(expected);
  });
});

describe("wheelShift", () => {
  const wheel = (
    deltaX: number,
    deltaY: number,
    shiftKey = false,
    deltaMode = 0
  ) => ({
    deltaX,
    deltaY,
    shiftKey,
    deltaMode,
  });
  it.each([
    ["a sideways trackpad swipe", wheel(40, 5), 40],
    ["shift and the wheel", wheel(0, 100, true), 100],
    ["a vertical wheel", wheel(0, 100), 0],
    ["a mostly vertical swipe", wheel(5, 40), 0],
    ["a wheel in lines moves 16 pixels a line", wheel(0, 3, true, 1), 48],
  ])("%s", (_case, event, expected) => {
    expect(wheelShift(event)).toBe(expected);
  });
});

describe("revealScroll", () => {
  const area = { left: 100, right: 900 };
  it.each([
    ["a cell already in view", { left: 400, right: 480 }, 50, 50],
    ["a cell hidden behind the names column", { left: 150, right: 230 }, 50, 0],
    ["a cell past the right edge", { left: 880, right: 960 }, 50, 110],
    ["never below zero", { left: 100, right: 180 }, 20, 0],
  ])("%s", (_case, cell, current, expected) => {
    expect(revealScroll(cell, area, 200, current)).toBe(expected);
  });
});
