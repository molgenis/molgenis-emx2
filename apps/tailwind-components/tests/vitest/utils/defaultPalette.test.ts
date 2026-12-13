import { describe, expect, test } from "vitest";
import { schemeBlues } from "d3";
import {
  categoricalColors,
  defaultColors,
  defaultPalette,
  mutedColor,
} from "../../../app/utils/viz";
import { readdirSync, readFileSync } from "node:fs";

const cssDir = `${process.cwd()}/app/assets/css/`;
const mainCss = readFileSync(`${cssDir}main.css`, "utf8");
const themeCss = readdirSync(`${cssDir}theme`).map((file) =>
  readFileSync(`${cssDir}theme/${file}`, "utf8")
);

function declarations(css: string): Record<string, string> {
  return Object.fromEntries(
    [...css.matchAll(/(--[\w-]+)\s*:\s*([^;]+);/g)].map((m) => [
      m[1],
      m[2].trim(),
    ])
  );
}

function resolve(value: string, tokens: Record<string, string>): string {
  const ref = value.match(/^var\((--[\w-]+)\)$/);
  return ref ? resolve(tokens[ref[1]] ?? "", tokens) : value;
}

const chartSurfaces = ["content", "table", "form", "modal"].map(
  (surface) => `--background-color-${surface}`
);

function chartBackgrounds(): string[] {
  const base = declarations(mainCss);
  const backgrounds = new Set<string>();
  for (const css of [mainCss, ...themeCss]) {
    const tokens = { ...base, ...declarations(css) };
    chartSurfaces.forEach((surface) =>
      backgrounds.add(resolve(tokens[surface] ?? "", tokens).toLowerCase())
    );
  }
  return [...backgrounds];
}

function luminance(hex: string): number {
  const [r, g, b] = [1, 3, 5].map((i) => {
    const c = parseInt(hex.slice(i, i + 2), 16) / 255;
    return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
  }) as [number, number, number];
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}

function contrast(a: string, b: string): number {
  const [hi, lo] = [luminance(a), luminance(b)].sort((x, y) => y - x) as [
    number,
    number
  ];
  return (hi + 0.05) / (lo + 0.05);
}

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

  test("up to 9 groups keep the blues", () => {
    expect(defaultPalette(5)).toEqual(schemeBlues[5]);
  });
});

describe("categorical palette contrast:", () => {
  test("every theme paints charts on a plain hex colour, dark ones included", () => {
    const backgrounds = chartBackgrounds();
    backgrounds.forEach((b) =>
      expect(b).toMatch(/^#[0-9a-f]{6}$|^#[0-9a-f]{3}$/)
    );
    expect(backgrounds).toEqual(
      expect.arrayContaining(["#fff", "#262626", "#1d1d1d"])
    );
  });

  test("12 distinct hex colours, used above 9 groups", () => {
    expect(categoricalColors).toHaveLength(12);
    expect(new Set(categoricalColors).size).toBe(12);
    expect(defaultPalette(12)).toEqual(categoricalColors);
  });

  test.each([...categoricalColors, mutedColor].map((c) => [c]))(
    "%s reaches 3:1 on every chart background",
    (color) => {
      chartBackgrounds().forEach((background) => {
        const bg =
          background.length === 4
            ? `#${[...background.slice(1)].map((c) => c + c).join("")}`
            : background;
        expect(contrast(color, bg)).toBeGreaterThanOrEqual(3);
      });
    }
  );
});
