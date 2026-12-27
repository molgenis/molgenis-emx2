import { describe, expect, it, vi } from "vitest";
import type {
  CubePageState,
  ICubePanel,
} from "../../../tailwind-components/types/cube";
import { decodeState, encodeState } from "../../app/util/cube";

const panels: ICubePanel[] = [
  {
    id: "p1",
    kind: "chart",
    dimension: { path: ["status"] },
    view: "chart",
    drill: [],
    order: "label",
    selected: ["Active", null],
  },
  {
    id: "p2",
    kind: "pivot",
    rows: [{ path: ["design"] }],
    columns: { path: ["countries"] },
    order: "count",
    selected: { rows: [], columns: ["Netherlands"] },
  },
];

const state: CubePageState = { root: "Collections", panels };
const asQuery = (query: ReturnType<typeof encodeState>) =>
  Object.fromEntries(
    Object.entries(query).filter(([, value]) => value !== undefined)
  );

describe("the cube page state in the URL", () => {
  it("round-trips the root and every panel, including a null selection", () => {
    expect(decodeState(asQuery(encodeState({}, state)))).toEqual(state);
  });

  it("keeps the other query keys, and drops panels when none is left", () => {
    const written = encodeState(
      { other: "x", panels: "[]", root: "Old" },
      { root: "Networks", panels: [] }
    );
    expect(asQuery(written)).toEqual({ other: "x", root: "Networks" });
  });

  it("clears root and panels when the state has neither", () => {
    expect(
      asQuery(
        encodeState({ root: "Old", panels: "[]" }, { root: null, panels: [] })
      )
    ).toEqual({});
  });

  it("opens a panel from an older URL, which has no order, in count order", () => {
    const { order: _, ...older } = panels[0]!;
    expect(
      decodeState({ root: "Collections", panels: JSON.stringify([older]) })
    ).toEqual({
      root: "Collections",
      panels: [{ ...panels[0], order: "count" }],
    });
  });

  it("opens empty without a root, also when the panels are there, as in an old URL", () => {
    const old = JSON.stringify(
      panels.map((panel) =>
        panel.kind === "chart"
          ? {
              ...panel,
              dimension: { rootTableId: "Collections", path: ["status"] },
            }
          : panel
      )
    );
    expect(decodeState({ panels: old })).toEqual({ root: null, panels: [] });
    expect(decodeState({})).toEqual({ root: null, panels: [] });
  });

  it("drops a panel that does not parse and keeps the page", () => {
    vi.spyOn(console, "error").mockImplementation(() => {});
    expect(
      decodeState({ root: "C", panels: JSON.stringify([{}, ...panels]) })
    ).toEqual({ root: "C", panels });
  });

  it.each([undefined, "", "{not json", '{"id":"p1"}', ["a", "b"], "[1]"])(
    "opens with no panels for panels %j",
    (raw) => {
      vi.spyOn(console, "error").mockImplementation(() => {});
      expect(decodeState({ root: "C", panels: raw })).toEqual({
        root: "C",
        panels: [],
      });
    }
  );

  it.each([undefined, "", ["a", "b"], null])(
    "opens with no root for %j",
    (raw) => {
      expect(decodeState({ root: raw })).toEqual({ root: null, panels: [] });
    }
  );
});
