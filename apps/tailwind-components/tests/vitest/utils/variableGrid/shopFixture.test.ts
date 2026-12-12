import { describe, it, expect } from "vitest";
import {
  generatedShopFixture,
  smallShopFixture,
} from "../../../../app/utils/variableGrid/shopFixture";
import { variableKey } from "../../../../app/utils/variableGrid/cellKey";
import type { Count, IFacetSelection } from "../../../../types/variableGrid";

const none = { sex: [], subpopulations: [] };

function kinds(cells: ReadonlyMap<string, ReadonlyMap<string, Count>>) {
  return new Set(
    [...cells.values()].flatMap((r) => [...r.values()]).map((c) => c.kind)
  );
}

describe("generatedShopFixture topics", () => {
  const { topics, variables } = generatedShopFixture(15, 100, 3);

  it("has 10 main topics with 5 subtopics each plus Area 11 with only Topic 51, and variables only under subtopics", () => {
    const roots = topics.filter((t) => !t.parent);
    expect(roots).toHaveLength(11);
    expect(topics.filter((t) => t.parent)).toHaveLength(51);
    for (const root of roots) {
      expect(topics.filter((t) => t.parent?.name === root.name)).toHaveLength(
        root.name === "Area 11" ? 1 : 5
      );
    }
    const rootNames = new Set(roots.map((t) => t.name));
    const used = variables.flatMap((v) => v.keywords ?? []).map((k) => k.name);
    expect(used.some((name) => rootNames.has(name))).toBe(false);
  });

  it("names the subtopics so that a person can type them", () => {
    expect(topics.map((t) => t.name)).toEqual(
      expect.arrayContaining(["Area 1", "Topic 7"])
    );
  });
});

describe("smallShopFixture", () => {
  const fixture = smallShopFixture(15);

  it("gives variables a human label that differs from the name", () => {
    expect(fixture.variables.every((v) => v.label && v.label !== v.name)).toBe(
      true
    );
  });

  it("has about 30 variables in 2 tables, 5 collection events and 2 variable sets", () => {
    expect(fixture.variables.length).toBeGreaterThanOrEqual(30);
    expect(new Set(fixture.variables.map((v) => v.table.name)).size).toBe(2);
    expect(fixture.collectionEvents).toHaveLength(5);
    expect(
      new Set(fixture.variables.flatMap((v) => v.variableSet?.name ?? []))
    ).toEqual(new Set(["Anthropometry", "Blood pressure"]));
  });

  it("puts one variable under two topics", () => {
    expect(fixture.variables.some((v) => (v.keywords?.length ?? 0) === 2)).toBe(
      true
    );
  });

  it("counts below threshold and leaves missing cells out", async () => {
    const { cells, total } = await fixture.countFunction(none);
    expect(total).toEqual({ kind: "count", n: 240 });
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

describe("generatedShopFixture", () => {
  it("defaults to the Lifelines scale of 37,000 variables in 26 collection events", () => {
    const full = generatedShopFixture(15);
    expect(full.variables).toHaveLength(37_000);
    expect(full.collectionEvents).toHaveLength(26);
  });

  const fixture = generatedShopFixture(15, 200, 10);

  it("has 10 collection events and answers a count for every variable", async () => {
    expect(fixture.collectionEvents).toHaveLength(10);
    expect((await fixture.countFunction(none)).cells.size).toBe(200);
  });

  it("scales the counts with the facet selection", async () => {
    const all = await fixture.countFunction(none);
    const male = await fixture.countFunction({ ...none, sex: ["male"] });
    expect(male.total).toEqual({ kind: "count", n: 750 });
    expect(all.total).toEqual({ kind: "count", n: 1500 });
    const key = variableKey({ table: "Generated", name: "var2" });
    expect(all.cells.get(key)?.get("E2")).not.toEqual(
      male.cells.get(key)?.get("E2")
    );
  });
});

describe("generatedShopFixture sets", () => {
  const fixture = generatedShopFixture(15, 2000);
  const setsOf = (topic: string) => {
    const own = fixture.variables.filter((v) =>
      v.keywords?.some((k) => k.name === topic)
    );
    return {
      sets: new Set(own.flatMap((v) => v.variableSet?.name ?? [])),
      loose: own.some((v) => v.variableSet === undefined),
    };
  };

  it.each([
    ["Topic 1", ["Set 1a", "Set 1b"], true],
    ["Topic 21", ["Set 21a", "Set 21b"], true],
    ["Topic 11", ["Set 11"], true],
    ["Topic 31", ["Set 31"], true],
    ["Topic 41", ["Set 41"], true],
    ["Topic 51", ["Set 51"], false],
    ["Topic 2", [], true],
  ])("%s has the sets %j", (topic, sets, loose) => {
    const found = setsOf(topic);
    expect(found.sets).toEqual(new Set(sets));
    expect(found.loose).toBe(loose);
  });
});

describe("participants per collection event", () => {
  const selections: IFacetSelection[] = [
    none,
    { ...none, sex: ["male"] },
    { ...none, subpopulations: ["GWAS"] },
    { ...none, sex: ["female"], ageGroup: { groups: ["30-39"], at: "E2" } },
  ];
  const numeric = (count: Count | undefined) =>
    count?.kind === "count"
      ? count.n
      : count?.kind === "belowThreshold"
      ? 0
      : -1;

  it.each([
    ["small", smallShopFixture(15)],
    ["generated", generatedShopFixture(15, 300, 6)],
  ])(
    "%s fixture: the header count is never below a cell of its column",
    async (_name, fixture) => {
      for (const selection of selections) {
        const result = await fixture.countFunction({
          ...selection,
          ageGroup: selection.ageGroup
            ? { ...selection.ageGroup, at: fixture.ageGroupEvents[0]! }
            : undefined,
        });
        expect(result.events).toBeDefined();
        for (const row of result.cells.values()) {
          for (const [event, count] of row) {
            expect(numeric(result.events!.get(event))).toBeGreaterThanOrEqual(
              numeric(count)
            );
          }
        }
      }
    }
  );
});
