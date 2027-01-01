import { enableAutoUnmount, mount } from "@vue/test-utils";
import { afterEach, describe, expect, test } from "vitest";
import { nextTick } from "vue";

import PieChart from "../../../../app/components/viz/PieChart/PieChart.vue";
import ColumnChart from "../../../../app/components/viz/ColumnChart/ColumnChart.vue";

enableAutoUnmount(afterEach);

function attach(component: any, props: Record<string, any>) {
  return mount(component, { props, attachTo: document.body });
}

function numbered(count: number): Record<string, number> {
  return Object.fromEntries(
    Array.from({ length: count }, (_, i) => [`Group ${i + 1}`, i + 1])
  );
}

describe("PieChart events", () => {
  test("a slice click right after mount emits the slice", async () => {
    const wrapper = attach(PieChart, {
      id: "pie-click",
      title: "t",
      data: { A: 3, B: 1 },
      clickEventsAreEnabled: true,
    });
    await nextTick();

    await wrapper.findAll("g.pie-group path")[1].trigger("click");
    expect(wrapper.emitted("slice-clicked")).toEqual([[{ B: 1 }]]);
  });

  test("a slice added by new data is clickable", async () => {
    const wrapper = attach(PieChart, {
      id: "pie-click-update",
      title: "t",
      data: { A: 3 },
      clickEventsAreEnabled: true,
    });
    await nextTick();
    await wrapper.setProps({ data: { A: 3, B: 1 } });
    await nextTick();

    await wrapper.findAll("g.pie-group path")[1].trigger("click");
    expect(wrapper.emitted("slice-clicked")).toEqual([[{ B: 1 }]]);
  });
});

describe("PieChart labelGap", () => {
  const smallSlices = { Big: 100, A: 1, B: 1, C: 1, D: 1, E: 1 };

  function labelYs(wrapper: ReturnType<typeof attach>, anchor: string) {
    return wrapper
      .findAll("g.pie-group text")
      .filter((text) => text.attributes("text-anchor") === anchor)
      .map((text) => Number(text.attributes("y")))
      .sort((a, b) => a - b);
  }

  test("without it, small slices' labels sit on their own centroids and collide", async () => {
    const wrapper = attach(PieChart, {
      id: "pie-no-gap",
      title: "t",
      data: smallSlices,
    });
    await nextTick();

    const ys = labelYs(wrapper, "end");
    const gaps = ys.slice(1).map((y, i) => y - ys[i]!);
    expect(Math.min(...gaps)).toBeLessThan(18);
  });

  test("labels on one side keep at least the gap between them, and the line ends at its label", async () => {
    const wrapper = attach(PieChart, {
      id: "pie-gap",
      title: "t",
      data: smallSlices,
      labelGap: 18,
    });
    await nextTick();

    for (const anchor of ["start", "end"]) {
      const ys = labelYs(wrapper, anchor);
      ys.slice(1).forEach((y, i) =>
        expect(y - ys[i]!).toBeGreaterThanOrEqual(17.999)
      );
    }
    wrapper.findAll("g.pie-group").forEach((group) => {
      const end = group.find("polyline").attributes("points")!.split(",");
      expect(Number(end[end.length - 1])).toBeCloseTo(
        Number(group.find("text").attributes("y"))
      );
    });
  });
});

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

  test("the legend lists one item per slice", async () => {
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
  test("a narrow axis gets fewer value ticks than a wide one, so the numbers never run together", async () => {
    const big = [{ id: "a", xValue: "Alpha", yValue: "102" }];
    const ticksAt = async (chartWidth: number) => {
      const wrapper = attach(
        ColumnChart,
        columnProps({
          id: `axis${chartWidth}`,
          horizontal: true,
          chartWidth,
          chartData: big,
        })
      );
      await nextTick();
      return wrapper
        .findAll("g.y-axis g.tick text")
        .map((t) => Number(t.element.textContent));
    };
    const narrow = await ticksAt(240);
    const wide = await ticksAt(900);
    expect(narrow.length).toBeLessThanOrEqual(3);
    expect(wide.length).toBeGreaterThan(narrow.length);
    const step = (narrow[1] ?? 0) - (narrow[0] ?? 0);
    expect(String(step / 10 ** Math.floor(Math.log10(step)))).toMatch(
      /^[125]$/
    );
  });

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

  test("category ticks run down the left axis and value ticks along the bottom", async () => {
    const wrapper = attach(ColumnChart, columnProps({ horizontal: true }));
    await nextTick();

    const labels = wrapper
      .findAll("g.x-axis g.tick text")
      .map((t) => t.element.firstChild?.textContent);
    expect(labels).toEqual(["Alpha", "Beta", "Gamma"]);
    wrapper.findAll("g.x-axis g.tick").forEach((tick) => {
      expect(tick.attributes("transform")).toMatch(
        /^translate\(0,[1-9][\d.]*\)$/
      );
    });
    wrapper.findAll("g.y-axis g.tick").forEach((tick) => {
      expect(tick.attributes("transform")).toMatch(/^translate\([\d.]+,0\)$/);
    });
  });

  test("the left margin grows with the longest label and the axis title", async () => {
    const left = async (label: string, extra: Record<string, any> = {}) => {
      const wrapper = attach(
        ColumnChart,
        columnProps({
          horizontal: true,
          chartData: [{ id: "a", xValue: label, yValue: "10" }],
          ...extra,
        })
      );
      await nextTick();
      const margin = Number(
        wrapper.get("g.chart-area").attributes("transform")?.match(/\d+/)?.[0]
      );
      wrapper.unmount();
      return margin;
    };

    const short = await left("Dutch");
    expect(await left("Netherlands, the kingdom of")).toBeGreaterThan(short);
    expect(await left("Dutch", { xAxisTitle: "Country" })).toBeGreaterThan(
      short
    );
  });

  test("a label beyond the cap is cut with an ellipsis and keeps its full text in a title", async () => {
    const longLabel = "Ontology term ".repeat(12).trim();
    const wrapper = attach(
      ColumnChart,
      columnProps({
        horizontal: true,
        chartData: [{ id: "a", xValue: longLabel, yValue: "10" }],
      })
    );
    await nextTick();

    const tick = wrapper.get("g.x-axis g.tick text");
    const shown = tick.element.firstChild?.textContent ?? "";
    expect(shown).toMatch(/…$/);
    expect(shown.length).toBeLessThan(longLabel.length);
    expect(tick.get("title").text()).toBe(longLabel);
    const margin = Number(
      wrapper.get("g.chart-area").attributes("transform")?.match(/\d+/)?.[0]
    );
    expect(margin).toBeLessThanOrEqual(260);
  });

  test("with fullLabels a long label wraps over lines and keeps all its words, and the margin stays within the share", async () => {
    const longLabel = "Ontology term ".repeat(12).trim();
    const wrapper = attach(
      ColumnChart,
      columnProps({
        horizontal: true,
        fullLabels: true,
        chartData: [{ id: "a", xValue: longLabel, yValue: "10" }],
      })
    );
    await nextTick();

    const lines = wrapper
      .findAll("g.x-axis g.tick text tspan")
      .map((line) => line.text());
    expect(lines.length).toBeGreaterThan(1);
    expect(lines.join(" ")).toBe(longLabel);
    expect(lines.some((line) => line.endsWith("…"))).toBe(false);
    expect(wrapper.get("g.x-axis g.tick text title").text()).toBe(longLabel);
    const margin = Number(
      wrapper.get("g.chart-area").attributes("transform")?.match(/\d+/)?.[0]
    );
    expect(margin).toBeLessThanOrEqual(260);
  });

  test("the right edge leaves room for the value of the longest bar", async () => {
    const room = async (yLabel: string) => {
      const wrapper = attach(
        ColumnChart,
        columnProps({
          horizontal: true,
          chartData: [{ id: "a", xValue: "Alpha", yValue: "10", yLabel }],
        })
      );
      await nextTick();
      const viewBoxWidth = Number(
        wrapper.get("svg").attributes("viewBox")?.split(" ")[2]
      );
      const translateX = Number(
        wrapper.get("g.chart-area").attributes("transform")?.match(/\d+/)?.[0]
      );
      const plotWidth = Number(wrapper.get("svg").attributes("width"));
      wrapper.unmount();
      return viewBoxWidth - translateX - plotWidth;
    };

    expect(await room("10")).toBeGreaterThan(0);
    expect(await room("1,000,000 participants")).toBeGreaterThan(
      await room("10")
    );
  });

  test("clicking a bar emits its row", async () => {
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

  test("a bar added by new data is clickable", async () => {
    const wrapper = attach(
      ColumnChart,
      columnProps({ horizontal: true, enableClickEvents: true })
    );
    await nextTick();
    await wrapper.setProps({
      chartData: [...rows, { id: "d", xValue: "Delta", yValue: "5" }],
    });
    await nextTick();

    await wrapper.findAll("g.columns rect")[3].trigger("click");
    expect(wrapper.emitted("column-clicked")?.[0][0]).toMatchObject({
      xValue: "Delta",
    });
  });

  test("a bar under the pointer still grows to its width when new data redraws the chart", async () => {
    const wrapper = attach(
      ColumnChart,
      columnProps({ horizontal: true, enableAnimations: true })
    );
    await nextTick();
    await new Promise((done) => setTimeout(done, 700));
    const grown = attrs(wrapper, "width");

    await wrapper.setProps({
      chartData: rows.map((row) => ({ ...row, fillColor: "#7f7f7f" })),
    });
    await nextTick();
    await wrapper.get("g.columns rect").trigger("mouseout");
    await new Promise((done) => setTimeout(done, 700));

    expect(attrs(wrapper, "width")).toEqual(grown);
  });

  test("with moreLabel the last row of the axis is a button that emits more-clicked, below the last bar and with no bar of its own", async () => {
    const wrapper = attach(
      ColumnChart,
      columnProps({
        horizontal: true,
        fullLabels: true,
        moreLabel: "Show next 10",
      })
    );
    await nextTick();

    const button = wrapper.get("g.x-axis foreignObject button");
    expect(button.text()).toBe("Show next 10");
    expect(button.attributes("type")).toBe("button");
    expect(wrapper.findAll("g.columns rect")).toHaveLength(3);
    const lastBarY = Math.max(...attrs(wrapper, "y"));
    const tick = button.element.closest("g.tick")!;
    const tickY = Number(
      /,\s*([\d.]+)\)/.exec(tick.getAttribute("transform")!)![1]
    );
    expect(tickY).toBeGreaterThan(lastBarY);
    await button.trigger("click");
    expect(wrapper.emitted("more-clicked")).toHaveLength(1);
  });

  test("the more button keeps focus when the chart redraws with more rows", async () => {
    const wrapper = attach(
      ColumnChart,
      columnProps({
        horizontal: true,
        fullLabels: true,
        moreLabel: "Show next 10",
      })
    );
    await nextTick();
    const button = wrapper.get("g.x-axis foreignObject button")
      .element as HTMLElement;
    button.focus();
    expect(document.activeElement).toBe(button);
    await wrapper.setProps({
      chartData: [...rows, { xValue: "extra", yValue: 4 }].map((r) => ({
        ...r,
      })),
    });
    await nextTick();
    expect(wrapper.findAll("g.columns rect")).toHaveLength(4);
    expect(document.activeElement).toBe(button);
    expect(wrapper.findAll("g.x-axis foreignObject button")).toHaveLength(1);
  });

  test("a vertical chart reserves no band for the more row", async () => {
    const plain = attach(ColumnChart, columnProps());
    const more = attach(
      ColumnChart,
      columnProps({ moreLabel: "Show next 10" })
    );
    await nextTick();
    expect(attrs(more, "width")).toEqual(attrs(plain, "width"));
    expect(more.find("g.x-axis foreignObject").exists()).toBe(false);
  });

  test("without moreLabel the axis holds no button", async () => {
    const wrapper = attach(ColumnChart, columnProps({ horizontal: true }));
    await nextTick();
    expect(wrapper.find("g.x-axis foreignObject").exists()).toBe(false);
  });

  test("without horizontal the bars still grow upward", async () => {
    const wrapper = attach(ColumnChart, columnProps());
    await nextTick();

    const heights = attrs(wrapper, "height");
    expect(heights[2] / heights[0]).toBeCloseTo(4);
    expect(new Set(attrs(wrapper, "width")).size).toBe(1);
  });
});

describe("ColumnChart values of 1000 and more", () => {
  test.each([false, true])(
    "reactive data keeps its number for bar length and shows it rounded (horizontal: %s)",
    async (horizontal) => {
      const wrapper = attach(
        ColumnChart,
        columnProps({
          horizontal,
          chartData: [
            { id: "a", xValue: "Alpha", yValue: "1200" },
            { id: "b", xValue: "Beta", yValue: "600" },
          ],
        })
      );
      await nextTick();
      await wrapper.setProps({
        chartData: [
          { id: "a", xValue: "Alpha", yValue: "1200" },
          { id: "b", xValue: "Beta", yValue: "600" },
        ],
      });
      await nextTick();

      const size = attrs(wrapper, horizontal ? "width" : "height");
      expect(size[0] / size[1]).toBeCloseTo(2);
      expect(wrapper.findAll("g.columns text").map((t) => t.text())).toEqual([
        "1,200",
        "600",
      ]);
    }
  );

  test("the data passed in is not rewritten", async () => {
    const chartData = [{ id: "a", xValue: "Alpha", yValue: "1200" }];
    attach(ColumnChart, columnProps({ chartData }));
    await nextTick();

    expect(chartData[0]?.yValue).toBe("1200");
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

  test.each([
    [
      ["Zeta", "Émile", "Alpha"],
      ["Alpha", "Zeta", "Émile"],
    ],
    [
      ["apple", "Banana"],
      ["Banana", "apple"],
    ],
  ])(
    "a grouped legend without a palette keeps the code unit order of %j",
    async (keys, expected) => {
      const data = keys.map((key, i) => ({
        id: `r${i}`,
        xValue: key,
        yValue: String(i + 1),
        primaryGroupValue: "one",
      }));
      const wrapper = attach(
        ColumnChart,
        columnProps({
          id: "col-order",
          chartType: { name: "Grouped column chart" },
          chartData: data,
          legendIsEnabled: true,
          legendPosition: { name: "top" },
        })
      );
      await nextTick();

      expect(wrapper.findAll("ul li").map((li) => li.text())).toEqual(expected);
    }
  );
});

describe("PieChart display labels", () => {
  test("keyLabels and valueLabels replace the key and the value on a slice", async () => {
    const wrapper = attach(PieChart, {
      id: "pie-labels",
      title: "t",
      data: { A: 3, B: 1 },
      keyLabels: { A: "Alpha" },
      valueLabels: { A: "three" },
    });
    await nextTick();

    const texts = wrapper
      .findAll("g.pie-group")
      .map((group) => group.findAll("tspan").map((t) => t.text()));
    expect(texts).toEqual([
      ["Alpha", "three"],
      ["B", "1%"],
    ]);
  });

  test("a slice without a palette entry gets the fallback grey", async () => {
    const wrapper = attach(PieChart, {
      id: "pie-fallback",
      title: "t",
      data: { A: 3, B: 1 },
      colorPalette: { A: "#ff0000" },
    });
    await nextTick();

    expect(
      wrapper.findAll("g.pie-group path").map((p) => p.attributes("fill"))
    ).toEqual(["#ff0000", "#ccc"]);
  });

  test("the additionalChartInfo slot renders above the chart", async () => {
    const wrapper = mount(PieChart, {
      props: { id: "pie-slot", title: "t", data: { A: 1 } },
      slots: { additionalChartInfo: "<a id='info'>edit</a>" },
    });
    await nextTick();

    expect(wrapper.find("#info").exists()).toBe(true);
  });
});
