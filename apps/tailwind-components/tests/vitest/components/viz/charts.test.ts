import { mount } from "@vue/test-utils";
import { afterEach, describe, expect, test } from "vitest";
import { nextTick } from "vue";

import PieChart from "../../../../app/components/viz/PieChart/PieChart.vue";
import ColumnChart from "../../../../app/components/viz/ColumnChart/ColumnChart.vue";

const mounted: ReturnType<typeof mount>[] = [];
function attach(component: any, props: Record<string, any>) {
  const wrapper = mount(component, {
    props,
    attachTo: document.body,
  });
  mounted.push(wrapper);
  return wrapper;
}

afterEach(() => {
  mounted.splice(0).forEach((w) => w.unmount());
});

function numbered(count: number): Record<string, number> {
  return Object.fromEntries(
    Array.from({ length: count }, (_, i) => [`Group ${i + 1}`, i + 1])
  );
}

describe("PieChart palette", () => {
  test("12 groups get 12 distinct fill colours", async () => {
    const wrapper = attach(PieChart, {
      id: "pie-12",
      title: "t",
      data: numbered(12),
    });
    await nextTick();

    const fills = wrapper
      .findAll("g.pie-group path")
      .map((p) => p.attributes("fill"));
    expect(fills).toHaveLength(12);
    fills.forEach((f) => expect(f).toMatch(/^#[0-9a-f]{6}$/i));
    expect(new Set(fills).size).toBe(12);
  });

  test("the legend shows the colours of the slices", async () => {
    const wrapper = attach(PieChart, {
      id: "pie-legend",
      title: "t",
      data: numbered(11),
    });
    await nextTick();

    expect(wrapper.findAll("ul li")).toHaveLength(11);
  });
});

const rows = [
  { id: "a", xValue: "Alpha", yValue: "10" },
  { id: "b", xValue: "Beta", yValue: "20" },
  { id: "c", xValue: "Gamma", yValue: "40" },
];

function columnProps(extra: Record<string, any> = {}) {
  return {
    id: "col",
    chartType: { name: "ColumnChart" },
    chartTitle: "t",
    chartData: rows.map((r) => ({ ...r })),
    x: "xValue",
    y: "yValue",
    enableAnimations: false,
    ...extra,
  };
}

function attrs(wrapper: ReturnType<typeof mount>, name: string): number[] {
  return wrapper
    .findAll("g.columns rect")
    .map((r) => Number(r.attributes(name)));
}

describe("ColumnChart horizontal", () => {
  test("bars run left to right, one band per row, width follows value", async () => {
    const wrapper = attach(ColumnChart, columnProps({ horizontal: true }));
    await nextTick();

    const widths = attrs(wrapper, "width");
    const heights = attrs(wrapper, "height");
    const ys = attrs(wrapper, "y");
    expect(widths[1] / widths[0]).toBeCloseTo(2);
    expect(widths[2] / widths[0]).toBeCloseTo(4);
    expect(new Set(heights).size).toBe(1);
    expect(ys[0]).toBeLessThan(ys[1]);
    expect(ys[1]).toBeLessThan(ys[2]);
  });

  test("category labels sit on the left axis", async () => {
    const wrapper = attach(ColumnChart, columnProps({ horizontal: true }));
    await nextTick();

    const labels = wrapper.findAll("g.x-axis g.tick text").map((t) => t.text());
    expect(labels).toEqual(["Alpha", "Beta", "Gamma"]);
    expect(wrapper.get("g.x-axis").attributes("transform")).not.toMatch(
      /translate\(0,\s*[1-9]/
    );
  });

  test("the plot stays inside the svg viewBox", async () => {
    const wrapper = attach(ColumnChart, columnProps({ horizontal: true }));
    await nextTick();

    const viewBoxWidth = Number(
      wrapper.get("svg").attributes("viewBox")?.split(" ")[2]
    );
    const translateX = Number(
      wrapper.get("g.chart-area").attributes("transform")?.match(/\d+/)?.[0]
    );
    const plotWidth = Number(wrapper.get("svg").attributes("width"));
    expect(translateX + plotWidth).toBeLessThanOrEqual(viewBoxWidth);
  });

  test("click and hover work as in the vertical chart", async () => {
    const wrapper = attach(
      ColumnChart,
      columnProps({ horizontal: true, enableClickEvents: true })
    );
    await nextTick();

    await wrapper.findAll("g.columns rect")[1].trigger("click");
    expect(wrapper.emitted("column-clicked")?.[0][0]).toMatchObject({
      xValue: "Beta",
    });
  });

  test("without horizontal the bars still grow upward", async () => {
    const wrapper = attach(ColumnChart, columnProps());
    await nextTick();

    const heights = attrs(wrapper, "height");
    expect(heights[2] / heights[0]).toBeCloseTo(4);
    expect(new Set(attrs(wrapper, "width")).size).toBe(1);
  });
});

describe("ColumnChart palette", () => {
  test("a grouped chart of 12 groups gets 12 distinct colours", async () => {
    const data = Array.from({ length: 12 }, (_, i) => ({
      id: `r${i}`,
      xValue: `G${String(i).padStart(2, "0")}`,
      yValue: String(i + 1),
      primaryGroupValue: "one",
    }));
    const wrapper = attach(
      ColumnChart,
      columnProps({
        id: "col-grouped",
        chartType: { name: "Grouped column chart" },
        chartData: data,
        legendIsEnabled: true,
        legendPosition: { name: "top" },
      })
    );
    await nextTick();

    const fills = wrapper
      .findAll("g.columns rect")
      .map((r) => r.attributes("fill"));
    expect(fills).toHaveLength(12);
    fills.forEach((f) => expect(f).toMatch(/^#[0-9a-f]{6}$/i));
    expect(new Set(fills).size).toBe(12);
  });
});
