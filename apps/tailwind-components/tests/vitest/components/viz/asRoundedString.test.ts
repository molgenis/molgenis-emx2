import { describe, expect, test } from "vitest";
import { asRoundedString } from "../../../../app/utils/viz/asRoundedString";

describe("Viz:round chart values:", () => {
  test("decimals are rounded to 1 place", () => {
    expect(asRoundedString(20.75)).toEqual("20.8");
    expect(asRoundedString(-20.251)).toEqual("-20.3");
  });

  test("integers are not changed", () => {
    expect(asRoundedString(12)).toEqual("12");
    expect(asRoundedString(-20)).toEqual("-20");
  });
});
