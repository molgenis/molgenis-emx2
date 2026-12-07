import { describe, expect, test } from "vitest";
import { generateAxisTickData } from "../../../../app/utils/viz";
import {
  recruitmentDataExample,
  recruitmentTargetExample,
  recruitmentByGender,
} from "../../../../app/utils/viz/data";

describe("viz:generate axis ticks:", () => {
  test("default use returns nice ticks", () => {
    const ticks = generateAxisTickData({ data: recruitmentDataExample });
    expect(ticks.min).toEqual(0);
    expect(ticks.max).toEqual(75);
    expect(ticks.limit).toEqual(80);
    expect(JSON.stringify(ticks.ticks)).toEqual("[0,10,20,30,40,50,60,70,80]");
  });

  test("max value auto-expands ticks", () => {
    const ticks = generateAxisTickData({
      data: recruitmentDataExample,
      maxValue: 100,
    });
    expect(ticks.min).toEqual(0);
    expect(ticks.max).toEqual(100);
    expect(ticks.limit).toEqual(100);
    expect(JSON.stringify(ticks.ticks)).toEqual(
      "[0,10,20,30,40,50,60,70,80,90,100]"
    );
  });

  test("custom ticks are integrated in the generator", () => {
    const customTicks = [0, 20, 40, 60, 80];
    const ticks = generateAxisTickData({ data: customTicks });
    expect(ticks.min).toEqual(0);
    expect(ticks.max).toEqual(80);
    expect(ticks.limit).toEqual(80);
    expect(JSON.stringify(customTicks)).toEqual("[0,20,40,60,80]");
  });
});
