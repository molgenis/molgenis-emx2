import { describe, expect, it } from "vitest";
import { formatCount } from "../../../app/utils/formatCount";

describe("formatCount", () => {
  it.each([
    [0, "0"],
    [60, "60"],
    [100, "100"],
    [101, "≈100"],
    [831, "≈800"],
    [949, "≈900"],
    [950, "1k"],
    [1000, "1k"],
    [1610, "2k"],
    [13620, "14k"],
  ])("formats %i as %s", (count, expected) => {
    expect(formatCount(count)).toBe(expected);
  });
});
