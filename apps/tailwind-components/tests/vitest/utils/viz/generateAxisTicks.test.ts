import { expect, test, describe } from "vitest";
import { generateAxisTickData } from "../../../../app/utils/viz";

import { recruitmentDataExample } from "../../../../app/utils/viz/data";

describe("generateAxisTickData (viz):", () => {
  test("ticks are nicely rounded between 0 and 80 by 10s", () => {
    const tickData = generateAxisTickData({ data: recruitmentDataExample });
    expect(tickData.min).toEqual(0);
    expect(tickData.max).toEqual(75);
    expect(tickData.limit).toEqual(80);
    expect(JSON.stringify(tickData.ticks)).toEqual(
      "[0,10,20,30,40,50,60,70,80]"
    );
  });

  test("specific max value return nicely generated ticks between 0 and 100", () => {
    const tickData = generateAxisTickData({
      data: recruitmentDataExample,
      maxValue: 100,
    });
    expect(tickData.min).toEqual(0);
    expect(tickData.max).toEqual(100);
    expect(tickData.limit).toEqual(100);
    expect(JSON.stringify(tickData.ticks)).toEqual(
      "[0,10,20,30,40,50,60,70,80,90,100]"
    );
  });

  test("custom ticks remain unchanged", () => {
    const tickData = generateAxisTickData({ data: [0, 25, 50, 75, 100] });
    expect(tickData.min).toEqual(0);
    expect(tickData.max).toEqual(100);
    expect(tickData.limit).toEqual(100);
    expect(JSON.stringify(tickData.ticks)).toEqual("[0,25,50,75,100]");
  });

  test("a tick count keeps the ticks few, at steps of 1, 2 or 5 times a power of ten", () => {
    const data = [{ id: "a", xValue: "a", yValue: "102" }];
    const few = generateAxisTickData({ data, tickCount: 4 });
    expect(few.ticks.length).toBeLessThanOrEqual(6);
    expect(few.ticks).toEqual([0, 50, 100, 150]);
    const many = generateAxisTickData({ data });
    expect(many.ticks.length).toBeGreaterThan(few.ticks.length);
    expect(few.limit).toBe(Math.max(...few.ticks));
  });
});
