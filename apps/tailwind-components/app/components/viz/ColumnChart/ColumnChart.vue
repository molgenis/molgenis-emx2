<script lang="ts" setup>
import { ref, computed, useTemplateRef, onMounted, watch } from "vue";
import { useEventListener, useResizeObserver } from "@vueuse/core";
import type { Selection } from "d3";

import {
  group,
  select,
  selectAll,
  scaleBand,
  scaleOrdinal,
  axisBottom,
  scaleLinear,
  axisLeft,
} from "d3";

const d3 = {
  group,
  select,
  selectAll,
  scaleBand,
  scaleOrdinal,
  axisBottom,
  scaleLinear,
  axisLeft,
};

import ChartTitle from "../ChartTitle.vue";
import ChartLegend from "../ChartLegend/ChartLegend.vue";

import {
  breakXAxisLabels,
  generateAxisTickData,
  newNumericAxisGenerator,
  newCategoricalAxisGenerator,
  selectMouseOverElements,
} from "../../../utils/viz";
import { asRoundedString } from "../../../utils/viz/asRoundedString.ts";
import { ColorPaletteGenerator } from "../../../utils/viz/ColorPaletteGenerator.ts";

import type { IStatisticalCharts, IChartData } from "../../../../types/cms.ts";

import type {
  NumericAxisTickData,
  CategoricalAxisTickData,
  LegendMarkerType,
} from "../../../../types/viz";

import { vizDelay, vizDurations } from "../../../utils/cms/constants.ts";
import { snapToRows, stickyBaseline } from "../../../utils/dashboard/barScroll";

interface IColumnChart extends IStatisticalCharts {
  horizontal?: boolean;
  fullLabels?: boolean;
  moreLabel?: string;
  inertIds?: string[];
  stickyAxis?: boolean;
}

const props = withDefaults(defineProps<IColumnChart>(), {
  chartWidth: 300,
  chartHeight: 300,
  yAxisMinValue: 0,
  topMargin: 35,
  rightMargin: 10,
  bottomMargin: 70,
  leftMargin: 45,
  fillColor: "#014f9e",
  hoverFillColor: "#53a9ff",
  enableHoverEvents: true,
  enableClickEvents: false,
  enableAnimations: true,
  showValuesOnLegendHoverEvent: false,
  horizontal: false,
  fullLabels: false,
});

const emits = defineEmits(["column-clicked", "more-clicked"]);

const container = useTemplateRef("container");
const parentElem = computed<HTMLElement>(() => {
  return container.value?.parentNode as HTMLElement;
});

const labelCharWidth = 7;
const maxLabelMargin = 200;
const maxLabelChars = Math.floor((maxLabelMargin - 20) / labelCharWidth);
const valueCharWidth = 8;

function shortLabel(label: string): string {
  return label.length > maxLabelChars
    ? `${label.slice(0, maxLabelChars - 1)}…`
    : label;
}

const svg = ref(); // receives d3.select
const chartArea = ref(); // receives d3.select
const chartColumns = ref(); // receives d3.select
const chartLabels = ref(); // receives d3.select
const legendData = ref<Record<string, string>>({});

const isGroupedColumnChart = computed<boolean>(() => {
  return props.chartType?.name === "Grouped column chart";
});

const groupedChartLegendPosition = computed<string>(() => {
  return props.legendPosition?.name as string;
});

const FULL_LABEL_SHARE = 0.45;
const containerWidth = ref<number>(0);
const width = ref<number>(0);
const height = computed<number>(() => {
  return props.chartHeight - props.topMargin - internalBottomMargin.value;
});

const isHorizontal = computed<boolean>(() => {
  return props.horizontal && !isGroupedColumnChart.value;
});

const categoryAxisTitle = computed(() => props.xAxisTitle);
const valueAxisTitle = computed(() => props.yAxisTitle);
const bottomTitle = computed(() =>
  isHorizontal.value ? valueAxisTitle.value : categoryAxisTitle.value
);
const leftTitle = computed(() =>
  isHorizontal.value ? categoryAxisTitle.value : valueAxisTitle.value
);

const legendIcon = computed<LegendMarkerType>(() => {
  const type = props.legendMarkerType?.name || "circle";
  return type as LegendMarkerType;
});

const internalLeftMargin = computed<number>(() => {
  if (isHorizontal.value) {
    const longest = Math.max(
      0,
      ...internalChartData.value.map((row: IChartData) => row.xValue.length)
    );
    const labels = Math.min(
      longest * labelCharWidth + 20,
      props.fullLabels
        ? Math.max(120, containerWidth.value * FULL_LABEL_SHARE)
        : maxLabelMargin
    );
    return Math.max(props.leftMargin, labels + (props.xAxisTitle ? 20 : 0));
  }
  return props.yAxisTitle ? props.leftMargin : 25;
});

const horizontalRightRoom = computed<number>(() => {
  const longest = Math.max(
    0,
    ...internalChartData.value.map((row: IChartData) => valueLabel(row).length)
  );
  return Math.max(props.rightMargin + 10, 5 + longest * valueCharWidth);
});

const internalBottomMargin = computed<number>(() => {
  return bottomTitle.value ||
    (!isHorizontal.value && props.breakXAxisTickLabelsAt) ||
    (!isHorizontal.value && hasNegativeValues.value)
    ? props.bottomMargin
    : 25;
});

const internalChartData = computed<IChartData[]>(() => {
  return props.chartData ?? [];
});

function roundedValue(row: IChartData): string {
  return asRoundedString(row.yValue);
}

function valueLabel(row: IChartData): string {
  return row.yLabel || roundedValue(row);
}

const groupedChartData = computed<Record<string, IChartData[]> | undefined>(
  () => {
    if (
      props.chartType?.name === "Grouped column chart" &&
      internalChartData.value
    ) {
      const data = d3.group(
        internalChartData.value,
        (row: IChartData) => row.primaryGroupValue
      );
      return data as unknown as Record<string, IChartData[]>;
    }
  }
);

const hasNegativeValues = computed<boolean>(() => {
  const yValues = internalChartData.value.map((row: IChartData) =>
    parseInt(row.yValue)
  ) as number[];
  return Math.min(...yValues) < 0;
});

const PX_PER_TICK = { horizontal: 64, vertical: 32 };
const tickCount = computed<number | undefined>(() => {
  const length = isHorizontal.value ? width.value : height.value;
  if (length <= 0) return undefined;
  const room = PX_PER_TICK[isHorizontal.value ? "horizontal" : "vertical"];
  return Math.max(2, Math.floor(length / room));
});

const yAxisData = computed<NumericAxisTickData>(() => {
  return generateAxisTickData({
    data:
      (props.yAxisTicks as number[]) ||
      (internalChartData.value as IChartData[]),
    minValue: props.yAxisMinValue,
    maxValue: props.yAxisMaxValue,
    tickCount: tickCount.value,
  });
});

const xAxisData = computed<CategoricalAxisTickData>(() => {
  const data = {
    count: 0,
    domains: [],
    palette: [],
  } as CategoricalAxisTickData;
  if (internalChartData.value) {
    const values = internalChartData.value.map((row: IChartData) => row.xValue);
    const valueColors = internalChartData.value.map((row: IChartData) => [
      row.xValue,
      row.fillColor || undefined,
    ]);
    data.count = values.length;
    data.domains = values;
    data.palette = Object.fromEntries(valueColors);
  }
  return data;
});

const xSubAxisData = computed<string[] | undefined>(() => {
  if (isGroupedColumnChart.value) {
    const uniquePrimaryGroupValues = new Set(
      internalChartData.value.map((row: IChartData) => {
        return row.primaryGroupValue as string;
      })
    );
    return [...uniquePrimaryGroupValues].sort();
  }
});

const xScale = computed(() => {
  const rangeEnd = isGroupedColumnChart.value
    ? (xSubScale.value?.bandwidth() as number)
    : isHorizontal.value
    ? height.value
    : width.value;
  return newCategoricalAxisGenerator({
    domains:
      props.moreLabel && isHorizontal.value
        ? [...xAxisData.value.domains, props.moreLabel]
        : xAxisData.value.domains,
    rangeEnd: rangeEnd,
  });
});

const xSubScale = computed(() => {
  if (isGroupedColumnChart.value && xSubAxisData.value) {
    return newCategoricalAxisGenerator({
      domains: xSubAxisData.value,
      rangeEnd: width.value,
      paddingInner: 0.15,
      paddingOuter: 0.15,
    });
  }
});

const yScale = computed(() => {
  return newNumericAxisGenerator({
    domainLimit: yAxisData.value.limit,
    domainMin: yAxisData.value.min,
    rangeStart: isHorizontal.value ? 0 : height.value,
    rangeEnd: isHorizontal.value ? width.value : 0,
  });
});

const colorPalette = computed(() => {
  const domains = [...new Set(xAxisData.value.domains)].sort();
  const palette = ColorPaletteGenerator({
    data: internalChartData.value,
    axisDomains: domains,
    isGroupedChart: isGroupedColumnChart.value,
    colorPalette: props.colorPalette,
    fillColor: props.fillColor,
    fallbackColor: "#ccc",
  });

  if (palette.legendData) {
    legendData.value = palette.legendData;
  }

  return palette.generator;
});

function wrapLabel(
  text: Selection<SVGTextElement, unknown, null, undefined>,
  label: string
) {
  const perLine = Math.max(
    8,
    Math.floor((internalLeftMargin.value - 20) / labelCharWidth)
  );
  const lines = label.split(" ").reduce<string[]>((done, word) => {
    const last = done.at(-1);
    if (last !== undefined && last.length + 1 + word.length <= perLine) {
      done[done.length - 1] = `${last} ${word}`;
    } else done.push(word);
    return done;
  }, []);
  const x = text.attr("x");
  text.text(null);
  lines.forEach((line, i) =>
    text
      .append("tspan")
      .attr("x", x)
      .attr("dy", i === 0 ? `${0.32 - (lines.length - 1) * 0.55}em` : "1.1em")
      .text(line)
  );
}

function renderMoreRow() {
  const row = chartArea.value
    .select("g.axes .x-axis")
    .selectAll(".tick")
    .filter((label: string) => label === props.moreLabel);
  row.selectAll("text").remove();
  const cell = row
    .selectAll("foreignObject")
    .data([null])
    .join((enter: any) => {
      const made = enter.append("foreignObject");
      made
        .append("xhtml:button")
        .attr("type", "button")
        .attr("class", "block ml-auto text-link underline text-body-base");
      return made;
    })
    .attr("x", -internalLeftMargin.value)
    .attr("y", -14)
    .attr("width", internalLeftMargin.value - 8)
    .attr("height", 28);
  cell
    .select("button")
    .text(props.moreLabel)
    .on("click", () => emits("more-clicked"));
}

function renderChartAxes() {
  if (chartArea.value) {
    let xAxis = isHorizontal.value
      ? d3
          .axisLeft(xScale.value)
          .tickFormat(props.fullLabels ? (label) => label : shortLabel)
      : d3.axisBottom(xScale.value);
    if (isGroupedColumnChart.value && xSubScale.value) {
      xAxis = d3.axisBottom(xSubScale.value);
    }

    const yAxis = (
      isHorizontal.value
        ? d3.axisBottom(yScale.value)
        : d3.axisLeft(yScale.value)
    ).tickValues(yAxisData.value.ticks);
    const chartAxisGroup = chartArea.value.select("g.axes");

    chartAxisGroup.select(".x-axis").call(xAxis);
    chartAxisGroup.select(".y-axis").call(yAxis);

    if (isHorizontal.value) {
      chartAxisGroup
        .select(".x-axis")
        .selectAll(".tick text")
        .each(function (this: SVGTextElement, label: string) {
          const text = d3.select(this);
          if (props.fullLabels) wrapLabel(text, label);
          text.append("title").text(label);
        });
    }
  }

  if (props.moreLabel && isHorizontal.value) renderMoreRow();

  if (props.breakXAxisTickLabelsAt && !isHorizontal.value) {
    breakXAxisLabels(svg.value, props.breakXAxisTickLabelsAt);
  }
}

function onMouseOver(row: IChartData) {
  let { rect, text } = selectMouseOverElements({
    svgChartArea: chartArea.value,
    row: row,
    isGroupedChart: isGroupedColumnChart.value,
    enableAnimations: props.enableAnimations,
  });

  rect.attr("fill", props.hoverFillColor);
  text.attr("opacity", 1);
}

function onMouseOut(row: IChartData) {
  let { rect, text } = selectMouseOverElements({
    svgChartArea: chartArea.value,
    row: row,
    isGroupedChart: isGroupedColumnChart.value,
    enableAnimations: props.enableAnimations,
  });

  rect.attr("fill", () => colorPalette.value(row.xValue));
  text.attr("opacity", 0);
}

function renderColumns() {
  const chartColumnArea = chartArea.value.select("g.columns");
  chartColumns.value = chartColumnArea
    .selectAll("rect")
    .data(internalChartData.value);
  chartLabels.value = chartColumnArea
    .selectAll("text")
    .data(internalChartData.value);

  let rectElem = chartColumns.value;
  if (props.enableAnimations) {
    rectElem = (
      isHorizontal.value
        ? chartColumns.value.attr("x", yScale.value(0)).attr("width", 0)
        : chartColumns.value.attr("y", yScale.value(0)).attr("height", 0)
    )
      .transition()
      .delay(vizDelay)
      .duration(vizDurations.withAnimations);
  }

  if (isHorizontal.value) {
    rectElem
      .attr("x", (row: IChartData) => {
        return yScale.value(Math.min(0, parseFloat(row.yValue)));
      })
      .attr("width", (row: IChartData) => {
        return Math.abs(yScale.value(parseFloat(row.yValue)) - yScale.value(0));
      });
  } else {
    rectElem
      .attr("y", (row: IChartData) => {
        const yValue = parseFloat(row.yValue);
        const yScaleValue = Math.max(0, yValue);
        return yScale.value(yScaleValue);
      })
      .attr("height", (row: IChartData) => {
        const yValue = parseFloat(row.yValue);
        const yScaleValue = yScale.value(yValue) - yScale.value(0);
        return Math.abs(yScaleValue);
      });
  }

  if (props.enableHoverEvents) {
    chartColumns.value
      .style("cursor", "pointer")
      .on("mouseover", (_: Event, row: IChartData) => onMouseOver(row))
      .on("mouseout", (_: Event, row: IChartData) => onMouseOut(row));
  }

  if (props.enableClickEvents) {
    chartColumns.value
      .style("cursor", "pointer")
      .on("click", (_: Event, row: IChartData) => {
        emits("column-clicked", row);
      });
  }
}

function renderChart() {
  svg.value = d3.select(`#${props.id}`);
  chartArea.value = svg.value.select("g.chart-area");

  containerWidth.value = parentElem.value?.offsetWidth || props.chartWidth;
  width.value =
    containerWidth.value - internalLeftMargin.value - props.rightMargin;

  renderChartAxes();
  renderColumns();
  stickAxis();
}

const scroller = computed(() =>
  props.stickyAxis
    ? container.value?.closest<HTMLElement>("[data-chart-scroll]") ?? null
    : null
);

function stickAxis() {
  const box = scroller.value;
  const svgElement = container.value?.querySelector("svg");
  const axis = svgElement?.querySelector<SVGGElement>("g.y-axis");
  if (!box || !svgElement || !axis || !isHorizontal.value) return;
  const drawn = svgElement.getBoundingClientRect();
  const scale = drawn.height / props.chartHeight;
  const top = drawn.top - box.getBoundingClientRect().top + box.scrollTop;
  const y = stickyBaseline({
    scrollTop: box.scrollTop - top,
    viewport: box.clientHeight,
    scale,
    topMargin: props.topMargin,
    bottomMargin: internalBottomMargin.value,
    baseline: height.value,
  });
  const stuck = y < height.value - 0.5;
  axis.style.transform = stuck ? `translate(0px, ${y}px)` : "";
  let backdrop = axis.querySelector<SVGRectElement>("rect.axis-backdrop");
  if (!backdrop) {
    backdrop = document.createElementNS("http://www.w3.org/2000/svg", "rect");
    backdrop.setAttribute("class", "axis-backdrop");
    backdrop.style.fill = "var(--background-color-content)";
    axis.prepend(backdrop);
  }
  backdrop.setAttribute("x", String(-internalLeftMargin.value));
  backdrop.setAttribute("y", "-1");
  backdrop.setAttribute("width", String(svgElement.viewBox.baseVal.width));
  backdrop.setAttribute("height", String(internalBottomMargin.value + 1));
  backdrop.style.display = stuck ? "" : "none";
  clipAbove(svgElement, stuck ? snapToRows(y, rowEnds()) : null);
}

function rowEnds(): number[] {
  const scale = xScale.value;
  const room = (scale.step() - scale.bandwidth()) / 2;
  return scale
    .domain()
    .map((key: string) => (scale(key) ?? 0) + scale.bandwidth() + room);
}

function clipAbove(svgElement: SVGSVGElement, line: number | null) {
  const clipId = `${props.id}-axis-clip`;
  let rect = svgElement.querySelector<SVGRectElement>(`#${clipId} rect`);
  if (!rect) {
    const clip = document.createElementNS(
      "http://www.w3.org/2000/svg",
      "clipPath"
    );
    clip.id = clipId;
    rect = document.createElementNS("http://www.w3.org/2000/svg", "rect");
    rect.setAttribute("x", "-10000");
    rect.setAttribute("y", "-10000");
    rect.setAttribute("width", "20000");
    clip.append(rect);
    svgElement.prepend(clip);
  }
  rect.setAttribute("height", String(10000 + (line ?? 0)));
  for (const part of ["g.columns", "g.x-axis"]) {
    const group = svgElement.querySelector<SVGGElement>(`g.chart-area ${part}`);
    if (line === null) group?.removeAttribute("clip-path");
    else group?.setAttribute("clip-path", `url(#${clipId})`);
  }
}

function onLegendMouseOver(event: string) {
  const delay = props.enableAnimations
    ? vizDurations.withAnimations
    : vizDurations.withoutAnimations;

  const columns = chartColumns.value
    .transition("legend")
    .delay(vizDelay)
    .duration(delay);

  columns.attr("opacity", (row: IChartData) => {
    return row.xValue !== event ? 0.125 : 1;
  });

  if (props.showValuesOnLegendHoverEvent) {
    const text = chartLabels.value
      .transition("legend")
      .delay(vizDelay)
      .duration(delay);
    text.attr("opacity", (row: IChartData) => {
      return row.xValue === event && row.yValue && parseInt(row.yValue) !== 0
        ? 1
        : 0;
    });
  }
}

function onLegendMouseOut() {
  const delay = props.enableAnimations
    ? vizDurations.withAnimations
    : vizDurations.withoutAnimations;

  const columns = chartColumns.value
    .transition("legend")
    .delay(vizDelay)
    .duration(delay);
  columns.attr("opacity", 1);

  if (props.showValuesOnLegendHoverEvent) {
    const text = chartLabels.value
      .transition("legend")
      .delay(vizDelay)
      .duration(delay);
    text.attr("opacity", 0);
  }
}

onMounted(() => {
  renderChart();
  useEventListener("resize", renderChart);
  if (scroller.value) {
    useEventListener(scroller.value, "scroll", stickAxis);
    useResizeObserver(scroller.value, stickAxis);
  }
});

watch(
  () => [props],
  () => {
    renderChart();
  },
  { deep: true, flush: "post" }
);
</script>

<template>
  <div
    ref="container"
    class="grid gap-1 w-full"
    :class="{
      chart_layout_default:
        !isGroupedColumnChart || (isGroupedColumnChart && !legendIsEnabled),
      chart_layout_with_legend_top:
        isGroupedColumnChart &&
        legendIsEnabled &&
        groupedChartLegendPosition === 'top',
      chart_layout_with_legend_bottom:
        isGroupedColumnChart &&
        legendIsEnabled &&
        groupedChartLegendPosition === 'bottom',
    }"
  >
    <ChartTitle
      :id="`${id}-context`"
      :title="(chartTitle as string)"
      :description="chartDescription"
      style="grid-area: context"
    >
    </ChartTitle>
    <ChartLegend
      v-if="isGroupedColumnChart && legendIsEnabled"
      :legend-id="`${id}-legend`"
      :data="(legendData as Record<string,any>)"
      :markerType="legendIcon"
      :enableClicks="false"
      :enableHovering="enableHoverEvents"
      @legend-item-mouseover="enableHoverEvents && onLegendMouseOver($event)"
      @legend-item-mouseout="enableHoverEvents && onLegendMouseOut()"
      style="grid-area: legend"
    />
    <div style="grid-area: chart">
      <slot name="additionalChartInfo"></slot>
      <svg
        :id="id"
        :width="width"
        :height="props.chartHeight"
        preserve-aspect-ratio="xMinYMin"
        :viewBox="`0 0 ${
          width + internalLeftMargin + (isHorizontal ? horizontalRightRoom : 0)
        } ${props.chartHeight}`"
      >
        <g
          class="chart-area"
          :transform="`translate(${
            isHorizontal ? internalLeftMargin : internalLeftMargin * 1.3
          }, ${topMargin})`"
        >
          <g class="columns">
            <g
              v-if="isGroupedColumnChart && xSubScale && groupedChartData"
              v-for="row in groupedChartData"
              :transform="`translate(${xSubScale(row[0] as unknown as string)}, 0)`"
              class="rect-group"
            >
              <g class="rect-subgroup">
                <rect
                  v-for="nestedRow in (row[1] as unknown as IChartData[])"
                  :key="nestedRow.id"
                  :data-x="nestedRow.xValue"
                  :data-y="roundedValue(nestedRow)"
                  :data-group="nestedRow.primaryGroupValue"
                  class="column"
                  :x="xScale(nestedRow.xValue as string)"
                  :width="xScale.bandwidth()"
                  :fill="(colorPalette(nestedRow.xValue) as string)"
                  :stroke="strokeColor ? strokeColor : undefined"
                  :stroke-width="strokeColor ? '1' : undefined"
                  :opacity="1"
                />
              </g>
              <g class="text-subgroup">
                <text
                  v-for="nestedRow in (row[1] as unknown as IChartData[])"
                  :key="nestedRow.id"
                  :data-x="nestedRow.xValue"
                  :data-y="roundedValue(nestedRow)"
                  :data-group="nestedRow.primaryGroupValue"
                  class="fill-chart-text text-body-base"
                  text-anchor="middle"
                  :opacity="0"
                  :x="xScale(nestedRow.xValue)"
                  :y="yScale(parseFloat(nestedRow.yValue))"
                  :dx="xScale.bandwidth() / 2"
                  :dy="parseFloat(nestedRow.yValue) < 0 ? '18px' : '-5px'"
                >
                  {{ valueLabel(nestedRow) }}
                </text>
              </g>
            </g>
            <g
              v-else
              v-for="row in internalChartData"
              class="rect-group"
              :key="row.xValue"
              :data-x="row.xValue"
              :data-y="roundedValue(row)"
            >
              <rect
                class="column"
                :class="{ 'pointer-events-none': inertIds?.includes(row.id) }"
                :data-x="row.xValue"
                :data-y="roundedValue(row)"
                :x="isHorizontal ? undefined : xScale(row.xValue)"
                :y="isHorizontal ? xScale(row.xValue) : undefined"
                :width="isHorizontal ? undefined : xScale.bandwidth()"
                :height="isHorizontal ? xScale.bandwidth() : undefined"
                :fill="(colorPalette(row.xValue) as string)"
                :stroke="row.strokeColor || strokeColor || undefined"
                :stroke-width="
                  row.strokeColor ? '3' : strokeColor ? '1' : undefined
                "
              />

              <text
                class="fill-chart-text text-body-base"
                :text-anchor="
                  isHorizontal
                    ? parseFloat(row.yValue) < 0
                      ? 'end'
                      : 'start'
                    : 'middle'
                "
                :data-x="row.xValue"
                :data-y="roundedValue(row)"
                :opacity="0"
                :x="
                  isHorizontal
                    ? yScale(parseFloat(row.yValue))
                    : xScale(row.xValue)
                "
                :y="
                  isHorizontal
                    ? xScale(row.xValue)
                    : yScale(parseFloat(row.yValue))
                "
                :dx="
                  isHorizontal
                    ? parseFloat(row.yValue) < 0
                      ? '-5px'
                      : '5px'
                    : xScale.bandwidth() / 2
                "
                :dy="
                  isHorizontal
                    ? xScale.bandwidth() / 2 + 5
                    : parseFloat(row.yValue) < 0
                    ? '18px'
                    : '-5px'
                "
              >
                {{ valueLabel(row) }}
              </text>
            </g>
          </g>
          <g
            class="axes [&_text]:fill-chart-text [&_text]:text-body-sm [&_line]:stroke-chart-paths [&_path]:stroke-chart-paths"
          >
            <g class="x-axis-zero" v-if="hasNegativeValues">
              <line
                class="domain"
                stroke="black"
                :x1="isHorizontal ? yScale(0) : 0"
                :x2="isHorizontal ? yScale(0) : width"
                :y1="isHorizontal ? 0 : yScale(0)"
                :y2="isHorizontal ? height : yScale(0)"
              ></line>
            </g>
            <g
              class="x-axis"
              :transform="
                isHorizontal
                  ? 'translate(0,0)'
                  : `translate(0,${hasNegativeValues ? height + 16 : height})`
              "
              :class="{
                '[&_path]:hidden [&_line]:hidden':
                  hasNegativeValues && !isHorizontal,
              }"
            ></g>
            <g
              class="y-axis"
              :transform="isHorizontal ? `translate(0,${height})` : undefined"
            ></g>
          </g>
        </g>
        <g class="titles">
          <text
            v-if="bottomTitle"
            class="fill-chart-text text-body-base"
            :x="width / 2"
            :y="
              isHorizontal
                ? height + internalBottomMargin * 0.9
                : yAxisData.min < 0
                ? yScale(yAxisData.min) + internalBottomMargin
                : yScale(0) + internalBottomMargin * 0.9
            "
            dy="0.5em"
          >
            {{ bottomTitle }}
          </text>
          <text
            v-if="leftTitle"
            class="fill-chart-text -rotate-90 text-body-base"
            text-anchor="middle"
            :x="-height * 0.55"
            :y="isHorizontal ? 12 : internalLeftMargin / 2"
            dy="-0.8em"
          >
            {{ leftTitle }}
          </text>
        </g>
      </svg>
    </div>
  </div>
</template>
