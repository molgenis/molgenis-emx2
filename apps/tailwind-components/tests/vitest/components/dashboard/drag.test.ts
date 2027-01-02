import { describe, expect, it } from "vitest";
import type { IDashboardLayout } from "../../../../types/dashboard";
import {
  cuePlacement,
  dropTarget,
  packPanels,
  type IPackItem,
} from "../../../../app/components/dashboard/drag";

const spec = { columns: 3, columnWidth: 300, gap: 16, rowHeight: 176 };
const size = { width: 932, height: 1500 };
const item = (
  id: string,
  height: IDashboardLayout["height"],
  width: IDashboardLayout["width"]
): IPackItem => ({
  id,
  layout: { height, width },
});
const owner = [
  item("p4", 3, 1),
  item("p1", 2, 2),
  item("p3", 1, 1),
  item("p2", 1, 1),
  item("p5", 4, 3),
];
const cell = (column: number, row: number) => ({
  x: column * 316 + 150,
  y: row * 192 + 80,
});
const at = (dragged: string, column: number, row: number, items = owner) => {
  const { x, y } = cell(column, row);
  return dropTarget(items, dragged, x, y, spec, size);
};
const rest = (dragged: string, index: number) => {
  const others = owner.filter((entry) => entry.id !== dragged);
  const moved = owner.find((entry) => entry.id === dragged)!;
  return [...others.slice(0, index), moved, ...others.slice(index)].map(
    (entry) => entry.id
  );
};

describe("packPanels", () => {
  it("places panels like dense grid flow: each in the first free spot in reading order", () => {
    expect(packPanels(owner, 3)).toEqual({
      p4: { column: 0, row: 0 },
      p1: { column: 1, row: 0 },
      p3: { column: 1, row: 2 },
      p2: { column: 2, row: 2 },
      p5: { column: 0, row: 3 },
    });
  });

  it("narrows a panel to the columns there are", () => {
    expect(packPanels([item("a", 1, 3), item("b", 1, 1)], 2)).toEqual({
      a: { column: 0, row: 0 },
      b: { column: 0, row: 1 },
    });
  });
});

describe("dropTarget with a wide panel next to a tall one", () => {
  it("puts the 2-column panel before the tall one from any point in the tall panel's cells", () => {
    for (const row of [0, 1, 2]) {
      const target = at("p1", 0, row)!;
      expect(rest("p1", target.index)[0]).toBe("p1");
      expect(target).toMatchObject({ index: 0, left: 0, top: 0 });
    }
  });

  it("shows the true landing: the dragged panel's own cells, in its own size", () => {
    expect(at("p1", 0, 0)).toMatchObject({
      left: 0,
      top: 0,
      width: 616,
      height: 368,
    });
  });

  it("keeps the order when the pointer is over the cells the panel holds now", () => {
    expect(at("p1", 1, 0)).toMatchObject({ index: 1, left: 316, top: 0 });
    expect(at("p1", 2, 1)).toMatchObject({ index: 1, left: 316, top: 0 });
  });

  it("reaches every distinct landing of a panel, though dense flow gives several orders the same one", () => {
    const landings = new Set<string>();
    for (let row = 0; row < 8; row++) {
      for (let column = 0; column < 3; column++) {
        const target = at("p1", column, row);
        if (target) landings.add(`${target.left},${target.top}`);
      }
    }
    expect([...landings].sort()).toEqual(["0,0", "316,0", "316,192"]);
  });

  it("lands a dragged panel in the empty area at the end", () => {
    const target = dropTarget(owner, "p3", 100, size.height - 10, spec, size)!;
    expect(target.index).toBe(4);
  });

  it("is null outside the grid, which cancels the drag", () => {
    expect(dropTarget(owner, "p1", -5, 10, spec, size)).toBeNull();
    expect(
      dropTarget(owner, "p1", 100, size.height + 5, spec, size)
    ).toBeNull();
  });
});

describe("cuePlacement", () => {
  const view = { width: 1000, height: 800 };
  const pointer = (x: number, y: number) => ({ x, y });

  it("sits right of and below the pointer when it fits", () => {
    expect(cuePlacement(pointer(100, 100), view)).toEqual({
      left: "116px",
      top: "116px",
    });
  });

  it("flips to the left of the pointer near the right edge, anchored by its right side", () => {
    expect(cuePlacement(pointer(900, 100), view)).toEqual({
      right: "116px",
      top: "116px",
    });
  });

  it("flips above the pointer near the bottom edge", () => {
    expect(cuePlacement(pointer(100, 760), view)).toEqual({
      left: "116px",
      bottom: "56px",
    });
  });
});
