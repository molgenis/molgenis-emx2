import { describe, it, expect } from "vitest";
import { variableKey } from "../../../../app/utils/variableGrid/rows";
import {
  fakeCountFunction,
  generatedShopFixture,
  smallShopFixture,
} from "../../../../app/utils/variableGrid/shopFixture";
import type {
  IFakeFixture,
  IFakeParticipant,
} from "../../../../app/utils/variableGrid/shopFixture";
import type { Count, IFacetSelection } from "../../../../types/variableGrid";

describe("fakeCountFunction", () => {
  const ref = (name: string, table = "T") => ({ table, name });
  const bmiKey = variableKey(ref("bmi"));

  const person = (over: Partial<IFakeParticipant>): IFakeParticipant => ({
    sex: "female",
    subpopulation: "UGLI",
    ageGroups: { "1A": "18-30", "2A": "30-40" },
    cells: [
      { variable: ref("bmi"), collectionEvent: "1A" },
      { variable: ref("bmi"), collectionEvent: "2A" },
    ],
    ...over,
  });

  const fixture: IFakeFixture = {
    threshold: 3,
    participants: [
      person({}),
      person({}),
      person({}),
      person({ sex: "male" }),
      person({ subpopulation: "DEEP" }),
      person({ ageGroups: { "1A": "40-50", "2A": "50-60" } }),
      person({ cells: [{ variable: ref("bmi"), collectionEvent: "2A" }] }),
      person({ cells: [] }),
    ],
  };

  const none: IFacetSelection = { sex: [], subpopulations: [] };
  const run = (selection: IFacetSelection) =>
    fakeCountFunction(fixture)(selection);
  const count = (n: number) => ({ kind: "count", n });
  const below = { kind: "belowThreshold" };
  const noData = { kind: "noData" };

  describe("fakeCountFunction", () => {
    it("counts participants in total", async () => {
      expect((await run(none)).total).toEqual(count(8));
    });

    it("returns below threshold for a small total", async () => {
      expect((await run({ ...none, sex: ["male"] })).total).toEqual(below);
    });

    it("is still pending after the microtasks have run", async () => {
      let settled = false;
      const pending = run(none).then(() => (settled = true));
      for (let i = 0; i < 10; i++) await Promise.resolve();
      expect(settled).toBe(false);
      await pending;
    });

    it.each([
      ["equal to the threshold is a count", 3, count(3)],
      ["one under the threshold is below threshold", 4, below],
    ])("a cell with n %s", async (_case, threshold, expected) => {
      const three = person({});
      const result = await fakeCountFunction({
        threshold,
        participants: [three, three, three],
      })(none);
      expect(result.cells.get(bmiKey)?.get("1A")).toEqual(expected);
    });

    it("leaves out cells nobody has, which read as no data", async () => {
      const result = await run({
        ...none,
        sex: ["male"],
        subpopulations: ["DEEP"],
      });
      expect(result.cells.get(bmiKey)).toBeUndefined();
    });

    it.each<[string, IFacetSelection, object, object]>([
      ["no facet", none, count(6), count(7)],
      ["sex female", { ...none, sex: ["female"] }, count(5), count(6)],
      ["sex male", { ...none, sex: ["male"] }, below, below],
      ["both sexes", { ...none, sex: ["female", "male"] }, count(6), count(7)],
      [
        "subpopulation UGLI",
        { ...none, subpopulations: ["UGLI"] },
        count(5),
        count(6),
      ],
      [
        "subpopulation DEEP",
        { ...none, subpopulations: ["DEEP"] },
        below,
        below,
      ],
      [
        "age group 18-30 at 1A",
        { ...none, ageGroup: { groups: ["18-30"], at: "1A" } },
        count(5),
        count(6),
      ],
      [
        "age group 40-50 at 1A",
        { ...none, ageGroup: { groups: ["40-50"], at: "1A" } },
        below,
        below,
      ],
      [
        "age group 30-40 at 2A",
        { ...none, ageGroup: { groups: ["30-40"], at: "2A" } },
        count(5),
        count(6),
      ],
      [
        "age group 50-60 at 2A",
        { ...none, ageGroup: { groups: ["50-60"], at: "2A" } },
        below,
        below,
      ],
      [
        "age group 18-30 at 2A, which nobody has",
        { ...none, ageGroup: { groups: ["18-30"], at: "2A" } },
        noData,
        noData,
      ],
      [
        "two age groups at 1A",
        { ...none, ageGroup: { groups: ["18-30", "40-50"], at: "1A" } },
        count(6),
        count(7),
      ],
    ])("facet %s changes the count", async (_case, selection, at1A, at2A) => {
      const cells = (await run(selection)).cells.get(bmiKey);
      expect(cells?.get("1A") ?? noData).toEqual(at1A);
      expect(cells?.get("2A") ?? noData).toEqual(at2A);
    });

    it("counts variables with the same name in different tables apart", async () => {
      const result = await fakeCountFunction({
        threshold: 1,
        participants: [
          person({
            cells: [{ variable: ref("x", "T1"), collectionEvent: "1A" }],
          }),
          person({
            cells: [{ variable: ref("x", "T2"), collectionEvent: "1A" }],
          }),
          person({
            cells: [{ variable: ref("x", "T2"), collectionEvent: "1A" }],
          }),
        ],
      })(none);
      expect(result.cells.get(variableKey(ref("x", "T1")))?.get("1A")).toEqual(
        count(1)
      );
      expect(result.cells.get(variableKey(ref("x", "T2")))?.get("1A")).toEqual(
        count(2)
      );
    });
  });
});

describe("shopFixture", () => {
  const none = { sex: [], subpopulations: [] };

  function kinds(cells: ReadonlyMap<string, ReadonlyMap<string, Count>>) {
    return new Set(
      [...cells.values()].flatMap((r) => [...r.values()]).map((c) => c.kind)
    );
  }

  describe("smallShopFixture", () => {
    const fixture = smallShopFixture(15);

    it("counts below threshold and leaves missing cells out", async () => {
      const { cells, total } = await fixture.countFunction(none);
      expect(total).toEqual({ kind: "count", n: 167_000 });
      expect(kinds(cells)).toEqual(new Set(["count", "belowThreshold"]));
      const never = cells.get(
        variableKey({ table: "Questionnaire", name: "never_collected" })
      );
      expect(never).toBeUndefined();
      expect(
        cells.get(variableKey({ table: "Core", name: "waist" }))?.has("3A")
      ).toBe(false);
    });

    it("changes the total for every facet value", async () => {
      const all = (await fixture.countFunction(none)).total;
      for (const selection of [
        ...fixture.sex.map((o) => ({ ...none, sex: [o.name] })),
        ...fixture.subpopulations.map((o) => ({
          ...none,
          subpopulations: [o.name],
        })),
        ...fixture.ageGroups.map((o) => ({
          ...none,
          ageGroup: { groups: [o.name], at: "1A" },
        })),
      ]) {
        expect((await fixture.countFunction(selection)).total).not.toEqual(all);
      }
    });
  });
});
