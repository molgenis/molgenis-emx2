import { describe, expect, test } from "vitest";
import { roundValue } from "../../../../app/utils/viz/roundValue";

describe("Viz:round chart values:", () => {
  test("decimals are rounded to 1 place", () => {
    expect(roundValue(20.75)).toEqual("20.8");
    expect(roundValue(-20.251)).toEqual("-20.3");
  });

  test("integers are not changed", () => {
    expect(roundValue(12)).toEqual("12");
    expect(roundValue(-20)).toEqual("-20");
  });
});
