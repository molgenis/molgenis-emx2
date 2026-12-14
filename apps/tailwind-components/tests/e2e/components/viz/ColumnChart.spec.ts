import { test, expect } from "@playwright/test";
import playwrightConfig from "../../../../playwright.config";

import { vizDurations, vizDelay } from "../../../../app/utils/cms/constants";

const chartAnimationDelay: number =
  (vizDelay + vizDurations.withAnimations) * 1.1;

const route = playwrightConfig?.use?.baseURL?.startsWith("http://localhost")
  ? playwrightConfig?.use?.baseURL
  : "/apps/tailwind-components/#/";

test.describe("ColumnChart", { tag: "@tw-components @tw-viz" }, () => {
  test.beforeEach(async ({ page }) => {
    await page.goto(`${route}viz/ColumnChart.story`);
    await page.locator("#column-chart-demo-1").waitFor();
  });

  test("columns and labels are rendered:", async ({ page }) => {
    const columns = await page
      .locator("#column-chart-demo-1 g.columns rect")
      .all();
    const columnLabels = await page
      .locator("#column-chart-demo-1 g.columns text")
      .all();
    expect(columns.length).toEqual(6);
    expect(columnLabels.length).toEqual(6);
    expect(await columnLabels[0].getAttribute("class")).toContain(
      "fill-chart-text"
    );
  });

  test("axis titles are rendered", async ({ page }) => {
    const axisTitles = await page
      .locator("#column-chart-demo-1 g.titles text")
      .all();
    expect(axisTitles.length).toEqual(2);
    expect(await axisTitles[0].getAttribute("class")).toContain(
      "fill-chart-text"
    );
  });

  test("axes are rendered", async ({ page }) => {
    const axisLines = await page
      .locator("#column-chart-demo-1 g.axes g path")
      .all();
    expect(axisLines.length).toEqual(2);

    const yAxisTicks = await page
      .locator("#column-chart-demo-1 g.axes g.y-axis g.tick")
      .all();
    const yAxisTickLines = await page
      .locator("#column-chart-demo-1 g.axes g.y-axis g.tick line")
      .all();
    const yAxisTickLabels = await page
      .locator("#column-chart-demo-1 g.axes g.y-axis g.tick text")
      .all();
    expect(yAxisTicks.length).toEqual(9);
    expect(yAxisTickLines.length).toEqual(9);
    expect(yAxisTickLabels.length).toEqual(9);

    const xAxisTicks = await page
      .locator("#column-chart-demo-1 g.axes g.x-axis g.tick")
      .all();
    const xAxisTickLines = await page
      .locator("#column-chart-demo-1 g.axes g.x-axis g.tick line")
      .all();
    const xAxisTickLabels = await page
      .locator("#column-chart-demo-1 g.axes g.x-axis g.tick text")
      .all();
    expect(xAxisTicks.length).toEqual(6);
    expect(xAxisTickLines.length).toEqual(6);
    expect(xAxisTickLabels.length).toEqual(6);

    const axes = await page.locator("#column-chart-demo-1 g.axes");
    expect(await axes.getAttribute("class")).toBe(
      "axes [&_text]:fill-chart-text [&_text]:text-body-sm [&_line]:stroke-chart-paths [&_path]:stroke-chart-paths"
    );
  });

  test("charts with negative values return axis at yScale(0)", async ({
    page,
  }) => {
    await page.locator("#column-chart-demo-2").waitFor();
    const line = await page.locator(
      "#column-chart-demo-2 g.axes .x-axis-zero line"
    );

    const x1 = (await line.getAttribute("x1")) as string;
    const x2 = (await line.getAttribute("x2")) as string;
    const y1 = (await line.getAttribute("y1")) as string;
    const y2 = (await line.getAttribute("y2")) as string;

    expect(parseInt(x1)).toEqual(0);
    expect(parseInt(x2)).toBeGreaterThan(0);
    expect(parseInt(y1)).toBeGreaterThan(0);
    expect(parseInt(y2)).toBeGreaterThan(0);
  });

  test("custom ticks render correct number of svg elements", async ({
    page,
  }) => {
    const yAxisTicks = await page
      .locator("#column-chart-demo-3 g.axes g.y-axis g.tick")
      .all();
    const yAxisTickLines = await page
      .locator("#column-chart-demo-3 g.axes g.y-axis g.tick line")
      .all();
    const yAxisTickLabels = await page
      .locator("#column-chart-demo-3 g.axes g.y-axis g.tick text")
      .all();
    expect(yAxisTicks.length).toEqual(5);
    expect(yAxisTickLines.length).toEqual(5);
    expect(yAxisTickLabels.length).toEqual(5);
  });

  test("hovering on column reveals data point", async ({ page }) => {
    await page.locator("#column-chart-demo-1 g.columns rect").first().hover();
    const rectTextElem = await page.locator(
      "#column-chart-demo-1 g.columns g:first-child text"
    );
    await page.waitForTimeout(chartAnimationDelay);
    expect(await rectTextElem.getAttribute("opacity")).toBe("1");
  });

  test("clicking on a columns emits data point", async ({ page }) => {
    await page.locator("#column-chart-demo-1 g.columns rect").first().click();
    const selection = await page.locator("output").first();
    expect(await selection.innerText()).toBe(
      'Clicked element: { "id": "value-jan", "xValue": "Jan", "yValue": "18" }'
    );
  });

  test("grouped column charts return the correct nested groups", async ({
    page,
  }) => {
    const allGroups = await page
      .locator("#column-chart-demo-3 g.rect-group")
      .all();
    const rectGroups = await page
      .locator("#column-chart-demo-3 g.rect-subgroup")
      .all();
    const textGroups = await page
      .locator("#column-chart-demo-3 g.text-subgroup")
      .all();
    const rectElems = await page
      .locator("#column-chart-demo-3 g.rect-subgroup rect.column")
      .all();
    const textElems = await page
      .locator("#column-chart-demo-3 g.text-subgroup text")
      .all();

    expect(allGroups.length).toEqual(5);
    expect(rectGroups.length).toEqual(5);
    expect(textGroups.length).toEqual(5);
    expect(rectElems.length).toEqual(15);
    expect(textElems.length).toEqual(15);
  });
});
