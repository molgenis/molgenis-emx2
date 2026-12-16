import { describe, expect, it } from "vitest";
import { conditionsFromPathQuery, mergeWithPageDefaults } from "./filterUtils";
import {
  ctaQueryFields,
  toLandingCards,
  type ILandingCtaInput,
} from "./landingCtas";
import type { IFilter } from "../../interfaces/types";

const term = (
  name: string,
  label = name,
  definition = `${name} definition`
) => ({ name, label, definition });

const base: ILandingCtaInput = {
  catalogueId: "LifeCycle",
  resourceTypes: [{ name: "Cohort study" }, { name: "Databank" }],
  counts: {
    collections: 5,
    networks: 2,
    variables: 7,
    byType: { "Cohort study": 3, Databank: 0 },
  },
  singleMode: false,
};

const titles = (input: ILandingCtaInput) =>
  toLandingCards(input).map((c) => (c.kind === "link" ? c.title : c.message));

describe("toLandingCards slot choice", () => {
  const own = { cta1: term("Variables") };
  const main = { cta1: term("Networks"), cta3: term("Collections") };
  const trio = ["Collections", "Networks", "Variables"];
  const cases: [string, Partial<ILandingCtaInput>, string[]][] = [
    ["own slots win over main", { own, main }, ["Variables"]],
    ["main when own is empty", { own: {}, main }, ["Networks", "Collections"]],
    ["main when own is missing", { main }, ["Networks", "Collections"]],
    ["trio when neither has a slot", { own: {}, main: {} }, trio],
    ["trio when there is no main catalogue", {}, trio],
    [
      "/all ignores own and starts at main",
      { catalogueId: "all", own, main },
      ["Networks", "Collections"],
    ],
    [
      "gap: cta1 and cta3 give two cards in slot order",
      { own: { cta1: term("Variables"), cta3: term("Networks") } },
      ["Variables", "Networks"],
    ],
    [
      "three slots keep slot order",
      {
        own: {
          cta1: term("Networks"),
          cta2: term("Variables"),
          cta3: term("Collections"),
        },
      },
      ["Networks", "Variables", "Collections"],
    ],
  ];
  it.each(cases)("%s", (_name, partial, expected) => {
    expect(titles({ ...base, ...partial })).toEqual(expected);
  });

  it("trio leaves out a card whose count is 0", () => {
    const counts = { ...base.counts, networks: 0, variables: 0 };
    expect(titles({ ...base, counts })).toEqual(["Collections"]);
  });

  it("a chosen slot shows with 0 rows", () => {
    const counts = { ...base.counts, collections: 0 };
    expect(
      toLandingCards({ ...base, counts, own: { cta1: term("Collections") } })
    ).toEqual([
      expect.objectContaining({ kind: "link", title: "Collections", count: 0 }),
    ]);
  });
});

describe("toLandingCards single mode", () => {
  const main = { cta1: term("Databank") };
  const ownVariables = { cta1: term("Variables") };
  it("uses the main catalogue set and ignores own", () => {
    expect(
      titles({ ...base, singleMode: true, main, own: ownVariables })
    ).toEqual(["Databank"]);
  });
  it("shows Collections alone when the main set is empty", () => {
    expect(
      titles({ ...base, singleMode: true, main: {}, own: ownVariables })
    ).toEqual(["Collections"]);
  });
  it("shows no card when Collections is alone and has 0 rows", () => {
    const counts = { ...base.counts, collections: 0 };
    expect(titles({ ...base, counts, singleMode: true, main: {} })).toEqual([]);
  });
  it("shows Collections alone when there is no main catalogue", () => {
    expect(titles({ ...base, singleMode: true })).toEqual(["Collections"]);
  });
});

describe("toLandingCards term mapping", () => {
  const one = (name: string) =>
    toLandingCards({ ...base, own: { cta1: term(name) } })[0];

  it.each([
    ["Collections", "/LifeCycle/collections", "image-link", 5],
    ["Networks", "/LifeCycle/networks", "image-diagram", 2],
    ["Variables", "/LifeCycle/variables", "image-diagram-2", 7],
  ])("%s links to its listing with its count", (name, link, image, count) => {
    expect(one(name)).toEqual({
      kind: "link",
      title: name,
      description: `${name} definition`,
      callToAction: name,
      image,
      link,
      count,
    });
  });

  it("Aggregates opens in a new tab without a count", () => {
    expect(one("Aggregates")).toEqual({
      kind: "link",
      title: "Aggregates",
      description: "Aggregates definition",
      callToAction: "Aggregates",
      image: "image-data-warehouse",
      link: "/Aggregates/aggregates/#/",
      external: true,
    });
  });

  it("a Resource types term links to the filtered collections with its type count", () => {
    const card = toLandingCards({
      ...base,
      own: { cta1: term("Cohort study", "Cohorts", "Observational study") },
    })[0];
    expect(card).toEqual({
      kind: "link",
      title: "Cohorts",
      description: "Observational study",
      callToAction: "Cohorts",
      image: "image-link",
      link:
        "/LifeCycle/collections?conditions=" +
        encodeURIComponent(
          '[{"id":"type","conditions":[{"name":"Cohort study"}]}]'
        ),
      count: 3,
    });
  });

  it("a type the backend omits for 0 rows still shows with count 0", () => {
    const card = toLandingCards({
      ...base,
      counts: { ...base.counts, byType: {} },
      own: { cta1: term("Databank") },
    })[0];
    expect(card).toMatchObject({ kind: "link", count: 0 });
  });

  it("an unknown term gives an error card", () => {
    expect(one("Nonsense")).toEqual({
      kind: "error",
      message: "Unknown CTA option Nonsense",
    });
  });

  it("the type link sets the type filter of the collections page", () => {
    const card = one("Cohort study");
    if (card?.kind !== "link") throw new Error("expected a link card");
    const conditions = conditionsFromPathQuery(
      new URL(card.link, "http://x").searchParams.get("conditions") ?? ""
    );
    const template: IFilter[] = [
      {
        id: "type",
        config: {
          label: "Collection type",
          type: "ONTOLOGY",
          ontologyTableId: "ResourceTypes",
          ontologySchema: "CatalogueOntologies",
          columnId: "type",
        },
        conditions: [],
      },
    ];
    const filters = mergeWithPageDefaults(template, conditions);
    expect(filters.find((f) => f.id === "type")).toMatchObject({
      conditions: [{ name: "Cohort study" }],
    });
  });
});

describe("toLandingCards default terms", () => {
  const ctaTerms = [
    term("Collections", "Browse collections", "Our collections"),
    term("Networks", "Our networks", "Our networks text"),
    term("Variables", "Our variables", "Our variables text"),
  ];
  const textOf = (input: ILandingCtaInput) =>
    toLandingCards(input).map((c) =>
      c.kind === "link" ? [c.title, c.callToAction, c.description] : [c.message]
    );

  it("the default trio takes label and definition from the loaded terms", () => {
    expect(textOf({ ...base, ctaTerms })).toEqual([
      ["Browse collections", "Browse collections", "Our collections"],
      ["Our networks", "Our networks", "Our networks text"],
      ["Our variables", "Our variables", "Our variables text"],
    ]);
  });

  it("the default trio keeps the built-in text without loaded terms", () => {
    expect(textOf(base)).toEqual([
      ["Collections", "Collections", "Data & sample collections"],
      ["Networks", "Networks", "Networks & Consortia"],
      ["Variables", "Variables", "Harmonised variables"],
    ]);
  });

  it("the lone Collections card of single mode takes the loaded term", () => {
    expect(textOf({ ...base, ctaTerms, singleMode: true })).toEqual([
      ["Browse collections", "Browse collections", "Our collections"],
    ]);
  });

  it("a filled slot keeps its own term", () => {
    expect(
      textOf({
        ...base,
        ctaTerms,
        own: { cta1: term("Variables", "Mine", "Mine text") },
      })
    ).toEqual([["Mine", "Mine", "Mine text"]]);
  });
});

describe("ctaQueryFields", () => {
  const columns = (...names: string[]) => names;
  it("selects the three slots when all columns exist", () => {
    const fields = ctaQueryFields(
      columns("id", "cta1", "cta2", "cta3", "name")
    );
    for (const slot of ["cta1", "cta2", "cta3"]) {
      expect(fields).toContain(`${slot} {name label definition}`);
    }
  });
  it.each([
    ["none", columns("id", "name")],
    ["only some", columns("id", "cta1", "cta3")],
    ["no columns at all", []],
  ])("is empty when the columns are missing: %s", (_name, cols) => {
    expect(ctaQueryFields(cols)).toBe("");
  });
});
