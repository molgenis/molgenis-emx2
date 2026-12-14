import { describe, expect, it, vi } from "vitest";
import type { ICubePanel } from "../../../tailwind-components/types/cube";
import { decodePanels, encodePanels } from "../../app/util/cube";

const panels: ICubePanel[] = [
  {
    id: "p1",
    kind: "chart",
    dimension: { rootTableId: "Collections", path: ["status"] },
    view: "chart",
    drill: [],
    order: "label",
    selected: ["Active", null],
  },
  {
    id: "p2",
    kind: "pivot",
    rows: { rootTableId: "Collections", path: ["design"] },
    columns: { rootTableId: "Collections", path: ["countries"] },
    order: "count",
    expanded: [],
    selected: { rows: [], columns: ["Netherlands"] },
  },
];

describe("panels in the URL", () => {
  it("round-trips every panel, including a null selection", () => {
    expect(decodePanels(encodePanels(panels))).toEqual(panels);
  });

  it("opens a panel from an older URL, which has no order, in count order", () => {
    const { order: _, ...older } = panels[0]!;
    expect(decodePanels(JSON.stringify([older]))).toEqual([
      { ...panels[0], order: "count" },
    ]);
  });

  it("drops the key when no panel is left", () => {
    expect(encodePanels([])).toBeUndefined();
  });

  it("drops a panel that does not parse and keeps the page", () => {
    vi.spyOn(console, "error").mockImplementation(() => {});
    expect(decodePanels("[1]")).toEqual([]);
    expect(decodePanels(JSON.stringify([{}, ...panels]))).toEqual(panels);
  });

  it.each([undefined, "", "{not json", '{"id":"p1"}', ["a", "b"]])(
    "opens empty for %j",
    (raw) => {
      vi.spyOn(console, "error").mockImplementation(() => {});
      expect(decodePanels(raw)).toEqual([]);
    }
  );
});
