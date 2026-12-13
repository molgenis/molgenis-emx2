import { describe, expect, it } from "vitest";
import { assembleGroups, REST_LABEL } from "../../../../app/utils/cube/rest";
import type { ICubeRow } from "../../../../types/cube";

const rows = (prefix: string, counts: number[]): ICubeRow[] =>
  counts.map((count, i) => ({
    _count: count,
    status: { name: `${prefix}${i + 1}` },
  }));

const countsOf = (result: ReturnType<typeof assembleGroups>) =>
  result.groups.map((group) => [group.label, group.count]);

const pageOne = rows("A", [30, 25, 20, 15, 10, 8, 6, 4, 2, 1]);
const pageTwo = rows("B", [9, 8, 7, 6, 5, 4, 3, 2, 1, 1]);

describe("assembleGroups on a dimension that splits the roots", () => {
  it("first page: top 10, the rest, then none, over the whole total", () => {
    const result = assembleGroups("split", {
      total: 200,
      withValue: 180,
      pages: [pageOne],
      path: ["status"],
    });
    expect(countsOf(result).slice(10)).toEqual([
      [REST_LABEL, 59],
      ["none", 20],
    ]);
    expect(result.restKey).toBe(REST_LABEL);
    expect(result.whole).toBe(200);
    expect(result.zoomed).toBe(false);
    expect(result.groups.reduce((sum, g) => sum + (g.count ?? 0), 0)).toBe(200);
  });

  it("a rest page holds the next 10 and the remaining rest, without none, and sums to the rest it came from", () => {
    const result = assembleGroups("split", {
      total: 200,
      withValue: 180,
      pages: [pageOne, pageTwo],
      path: ["status"],
    });
    expect(result.zoomed).toBe(true);
    expect(result.whole).toBe(59);
    expect(countsOf(result)[10]).toEqual([REST_LABEL, 13]);
    expect(result.groups.map((g) => g.label)).not.toContain("none");
    expect(result.groups.reduce((sum, g) => sum + (g.count ?? 0), 0)).toBe(59);
  });

  it("a short last page has no rest, even when the counts do not add up", () => {
    const result = assembleGroups("split", {
      total: 200,
      withValue: 180,
      pages: [pageOne, rows("B", [9, 3])],
      path: ["status"],
    });
    expect(result.restKey).toBeNull();
    expect(result.groups).toHaveLength(2);
  });

  it("leaves out none and the rest when they are 0", () => {
    const result = assembleGroups("split", {
      total: 121,
      withValue: 121,
      pages: [pageOne],
      path: ["status"],
    });
    expect(result.groups).toHaveLength(10);
    expect(result.restKey).toBeNull();
  });

  it("gives the rest a suffix only when a group already has its name", () => {
    const named = [
      { _count: 5, status: { name: REST_LABEL } },
      ...rows("A", [4, 3, 2, 1, 1, 1, 1, 1, 1]),
    ];
    const result = assembleGroups("split", {
      total: 30,
      withValue: 30,
      pages: [named],
      path: ["status"],
    });
    expect(result.restKey).toBe(`${REST_LABEL} (2)`);
    expect(result.idByKey.get(REST_LABEL)).toBe(REST_LABEL);
    expect(result.idByKey.has(`${REST_LABEL} (2)`)).toBe(false);
  });
});

describe("assembleGroups on a dimension whose groups overlap", () => {
  it("keeps every page, adds none, has no rest, and offers more after a full page", () => {
    const result = assembleGroups("overlap", {
      total: 100,
      withValue: 80,
      pages: [pageOne, pageTwo],
      path: ["status"],
    });
    expect(result.groups).toHaveLength(21);
    expect(countsOf(result).at(-1)).toEqual(["none", 20]);
    expect(result.restKey).toBeNull();
    expect(result.hasMore).toBe(true);
    expect(result.whole).toBe(100);
  });

  it("offers no more after a short page", () => {
    const result = assembleGroups("overlap", {
      total: 100,
      withValue: 100,
      pages: [pageOne.slice(0, 3)],
      path: ["status"],
    });
    expect(result.hasMore).toBe(false);
    expect(result.groups).toHaveLength(3);
  });
});
