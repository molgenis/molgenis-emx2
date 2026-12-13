import { describe, expect, test } from "vitest";
import { defaultColors, defaultPalette } from "../../../app/utils/viz";

describe("defaultPalette (viz):", () => {
  test.each([1, 2, 3, 9])("gives %i distinct colours up to 9", (n) => {
    const colors = defaultPalette(n);
    expect(colors).toHaveLength(n);
    expect(new Set(colors).size).toBe(n);
  });

  test.each([10, 12])("gives %i distinct hex colours above 9", (n) => {
    const colors = defaultPalette(n);
    expect(colors).toHaveLength(n);
    expect(new Set(colors).size).toBe(n);
    colors.forEach((c) => expect(c).toMatch(/^#[0-9a-f]{6}$/i));
  });

  test("keeps the first colours when more are asked for", () => {
    expect(defaultPalette(12).slice(0, 10)).toEqual(defaultPalette(10));
  });

  test("defaultColors gives each key its palette colour in order", () => {
    const keys = ["a", "b", "c", "d", "e", "f", "g", "h", "i", "j", "k"];
    expect(Object.values(defaultColors(keys))).toEqual(defaultPalette(11));
    expect(Object.keys(defaultColors(keys))).toEqual(keys);
  });
});
