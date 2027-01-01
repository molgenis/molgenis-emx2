import type { IColumn } from "../../../../../metadata-utils/src/types";
import { describe, expect, it } from "vitest";
import type { IDashboardPanel } from "../../../../types/dashboard";
import type { IFieldNode } from "../../../../app/utils/dashboard/dimensionNodes";
import {
  applyField,
  fieldTag,
  type FieldAction,
} from "../../../../app/utils/dashboard/fields";
import * as c from "./fixtures";

const node = (kind: IFieldNode["kind"], ...path: string[]): IFieldNode => ({
  kind,
  dimension: {
    value: path.join("/"),
    label: path.join(" › "),
    path,
    columns: path.map((id) => c.columnsOf[id]!),
  },
});

const layout = { height: 4, width: 1 } as const;

const chart: IDashboardPanel = {
  id: "p1",
  kind: "chart",
  dimension: { path: ["status"] },
  view: "chart",
  order: "count",
  selected: ["Active"],
  layout,
};

const pivot: IDashboardPanel = {
  id: "p2",
  kind: "pivot",
  rows: [{ path: ["design"] }],
  columns: { path: ["countries"] },
  order: "count",
  selected: { rows: ["Cohort"], columns: ["Germany"] },
  layout: { height: 4, width: 2 },
};

const apply = (
  panels: IDashboardPanel[],
  field: IFieldNode,
  action: FieldAction
) => applyField(panels, field, action, c.resolve);

describe("applyField: the Add menu", () => {
  it("adds a chart, a pivot or a count tile with the next id, the default size and the path", () => {
    const [, added] = apply([chart], node("column", "design"), {
      to: "chart",
    });
    expect(added).toMatchObject({
      id: "p2",
      kind: "chart",
      dimension: { path: ["design"] },
      layout: { height: 3, width: 1 },
      selected: [],
    });
    expect(
      apply([chart], node("column", "design"), { to: "pivot" }).at(-1)
    ).toMatchObject({
      kind: "pivot",
      rows: [{ path: ["design"] }],
      layout: { height: 2, width: 2 },
    });
    expect(
      apply([chart], node("column", "countries"), { to: "chart" }).at(-1)
    ).toMatchObject({ kind: "chart", layout: { height: 3, width: 2 } });
    expect(
      apply([chart], node("table", "subpopulations"), { to: "count" }).at(-1)
    ).toMatchObject({
      kind: "count",
      path: ["subpopulations"],
      layout: { height: 1, width: 1 },
    });
  });

  it("offers a count tile for a table only, and a chart or pivot for a column only", () => {
    const panels = [chart];
    expect(apply(panels, node("column", "design"), { to: "count" })).toBe(
      panels
    );
    expect(
      apply(panels, node("table", "subpopulations"), { to: "chart" })
    ).toBe(panels);
    expect(
      apply(panels, node("table", "subpopulations"), { to: "pivot" })
    ).toBe(panels);
  });
});

describe("applyField: a drop on a panel", () => {
  it("replaces the dimension of a chart and clears its selection", () => {
    const [next] = apply([chart], node("column", "design"), {
      to: "replace",
      panelId: "p1",
    });
    expect(next).toMatchObject({
      id: "p1",
      dimension: { path: ["design"] },
      selected: [],
      layout,
    });
  });

  it("adds a row level to a pivot and keeps its selections", () => {
    const [next] = apply([pivot], node("column", "status"), {
      to: "level",
      panelId: "p2",
      edge: "rows",
    });
    expect(next).toMatchObject({
      rows: [{ path: ["design"] }, { path: ["status"] }],
      selected: { rows: ["Cohort"], columns: ["Germany"] },
    });
  });

  it("sets the column dimension of a pivot and clears the column selection", () => {
    const [next] = apply([pivot], node("column", "status"), {
      to: "level",
      panelId: "p2",
      edge: "columns",
    });
    expect(next).toMatchObject({
      columns: { path: ["status"] },
      selected: { rows: ["Cohort"], columns: [] },
    });
  });

  it("changes nothing when the pivot holds the dimension already, has three row levels, or the target is no fit", () => {
    const full: IDashboardPanel = {
      ...pivot,
      rows: [
        { path: ["design"] },
        { path: ["status"] },
        { path: ["organisation"] },
      ],
    } as IDashboardPanel;
    const drop = (
      panels: IDashboardPanel[],
      field: IFieldNode,
      action: FieldAction
    ) => expect(apply(panels, field, action)).toBe(panels);
    drop([pivot], node("column", "design"), {
      to: "level",
      panelId: "p2",
      edge: "columns",
    });
    drop([pivot], node("column", "countries"), {
      to: "level",
      panelId: "p2",
      edge: "rows",
    });
    drop([full], node("column", "multipleEntries"), {
      to: "level",
      panelId: "p2",
      edge: "rows",
    });
    drop([chart], node("column", "design"), {
      to: "level",
      panelId: "p1",
      edge: "rows",
    });
    drop([pivot], node("column", "design"), { to: "replace", panelId: "p2" });
    drop([chart], node("table", "subpopulations"), {
      to: "replace",
      panelId: "p1",
    });
  });
});

describe("fieldTag", () => {
  it("is the column's EMX2 type name in lower case, for every type", () => {
    const columns = [
      "status",
      "countries",
      "subpopulations",
      "dataSources",
      "organisation",
      "multipleEntries",
      "startDate",
      "startDates",
      "issued",
      "participants",
    ].map((id) => c.columnsOf[id]!);
    expect([
      ...columns.map(fieldTag),
      fieldTag({ id: "name", columnType: "STRING" } as IColumn),
    ]).toEqual([
      "ontology",
      "ontology_array",
      "refback",
      "ref_array",
      "ref",
      "bool",
      "date",
      "date_array",
      "datetime",
      "non_negative_int",
      "string",
    ]);
  });
});
