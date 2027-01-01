import { enableAutoUnmount, mount } from "@vue/test-utils";
import { afterEach, describe, expect, test } from "vitest";
import { nextTick } from "vue";

import CmsPieChart from "../../../../app/components/cms/pieChart/PieChart.vue";
import VizPieChart from "../../../../app/components/viz/PieChart/PieChart.vue";

enableAutoUnmount(afterEach);

const chartData = [
  { id: "a", xValue: "Group A", yValue: "11" },
  {
    id: "b",
    xValue: "Group B",
    yValue: "48.456",
    xLabel: "Bee",
    yLabel: "48%",
  },
  { id: "c", xValue: "Group C", yValue: "32" },
];

function attach(props: Record<string, unknown> = {}) {
  return mount(CmsPieChart, {
    props: {
      id: "cms-pie",
      chartType: { name: "Pie chart" },
      chartTitle: "Title",
      chartDescription: "About",
      chartData,
      x: "xValue",
      y: "yValue",
      ...props,
    },
    attachTo: document.body,
  });
}

describe("CMS PieChart", () => {
  test("renders the viz PieChart with the title and description mapped", async () => {
    const wrapper = attach();
    await nextTick();

    const viz = wrapper.findComponent(VizPieChart);
    expect(viz.exists()).toBe(true);
    expect(viz.props("title")).toBe("Title");
    expect(viz.props("description")).toBe("About");
    expect(viz.props("asDonutChart")).toBe(true);
  });

  test("draws the slices largest first, with labels and rounded values", async () => {
    const wrapper = attach();
    await nextTick();

    const slices = wrapper.findAll("g.pie-group").map((group) => ({
      key: group.attributes("data-group"),
      text: group.findAll("tspan").map((t) => t.text()),
    }));
    expect(slices).toEqual([
      { key: "Group B", text: ["Bee", "48%"] },
      { key: "Group C", text: ["Group C", "32"] },
      { key: "Group A", text: ["Group A", "11"] },
    ]);
  });

  test("a configured colour palette colours the slices and the legend", async () => {
    const wrapper = attach({
      colorPalette: [
        { value: "Group A", color: "#111111" },
        { value: "Group B", color: "#222222" },
        { value: "Group C", color: "#333333" },
      ],
    });
    await nextTick();

    const fills = Object.fromEntries(
      wrapper
        .findAll("g.pie-group")
        .map((g) => [
          g.attributes("data-group"),
          g.find("path").attributes("fill"),
        ])
    );
    expect(fills).toEqual({
      "Group A": "#111111",
      "Group B": "#222222",
      "Group C": "#333333",
    });
    expect(wrapper.findAll("[data-legend-item]")).toHaveLength(3);
  });

  test("legend position, label and value switches and a click map to the viz pie", async () => {
    const wrapper = attach({
      legendPosition: { name: "bottom" },
      showPieChartValues: false,
      enableClickEvents: true,
    });
    await nextTick();

    expect(wrapper.classes()).toContain("chart_layout_with_legend_bottom");
    expect(wrapper.find("g.pie-group text").text()).toBe("Bee");

    await wrapper.findAll("g.pie-group path")[0]!.trigger("click");
    expect(wrapper.emitted("slice-clicked")).toEqual([[{ "Group B": 48.46 }]]);
  });

  test("the legend can be switched off", async () => {
    const wrapper = attach({ legendIsEnabled: false });
    await nextTick();

    expect(wrapper.find("[data-legend-item]").exists()).toBe(false);
    expect(wrapper.classes()).toContain("chart_layout_default");
  });
});
