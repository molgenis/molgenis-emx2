import type { ICatalogues, IOntologyNode } from "../../interfaces/catalogue";

type CtaSlots = Pick<ICatalogues, "cta1" | "cta2" | "cta3">;

export interface ILandingCtaInput {
  catalogueId: string;
  own?: CtaSlots;
  main?: CtaSlots;
  resourceTypes: Pick<IOntologyNode, "name">[];
  counts: {
    collections: number;
    networks: number;
    variables: number;
    byType: Record<string, number>;
  };
  singleMode: boolean;
  ctaTerms?: Pick<IOntologyNode, "name" | "label" | "definition">[];
}

export type LandingCard =
  | {
      kind: "link";
      title: string;
      description?: string;
      callToAction: string;
      image: string;
      link: string;
      count?: number;
      external?: boolean;
    }
  | { kind: "error"; message: string };

type Term = Pick<IOntologyNode, "name" | "label" | "definition">;

const COLLECTIONS: Term = {
  name: "Collections",
  definition: "Data & sample collections",
};
const NETWORKS: Term = {
  name: "Networks",
  definition: "Networks & Consortia",
};
const VARIABLES: Term = {
  name: "Variables",
  definition: "Harmonised variables",
};

function filledTerms(slots?: CtaSlots): Term[] {
  return [slots?.cta1, slots?.cta2, slots?.cta3].filter(
    (term): term is IOntologyNode => !!term?.name
  );
}

function chooseTerms(input: ILandingCtaInput): {
  terms: Term[];
  hideEmpty: boolean;
} {
  const mainTerms = filledTerms(input.main);
  const loaded = (builtIn: Term): Term =>
    input.ctaTerms?.find((term) => term.name === builtIn.name) ?? builtIn;
  const ownTerms =
    input.singleMode || input.catalogueId === "all"
      ? []
      : filledTerms(input.own);
  if (ownTerms.length) return { terms: ownTerms, hideEmpty: false };
  if (mainTerms.length) return { terms: mainTerms, hideEmpty: false };
  return {
    terms: (input.singleMode
      ? [COLLECTIONS]
      : [COLLECTIONS, NETWORKS, VARIABLES]
    ).map(loaded),
    hideEmpty: true,
  };
}

function toCard(term: Term, input: ILandingCtaInput): LandingCard {
  const { catalogueId, counts } = input;
  const text = {
    title: term.label || term.name,
    description: term.definition,
    callToAction: term.label || term.name,
  };
  switch (term.name) {
    case "Collections":
      return {
        kind: "link",
        ...text,
        image: "image-link",
        link: `/${catalogueId}/collections`,
        count: counts.collections,
      };
    case "Networks":
      return {
        kind: "link",
        ...text,
        image: "image-diagram",
        link: `/${catalogueId}/networks`,
        count: counts.networks,
      };
    case "Variables":
      return {
        kind: "link",
        ...text,
        image: "image-diagram-2",
        link: `/${catalogueId}/variables`,
        count: counts.variables,
      };
    case "Aggregates":
      return {
        kind: "link",
        ...text,
        image: "image-data-warehouse",
        link: "/Aggregates/aggregates/#/",
        external: true,
      };
  }
  if (input.resourceTypes.some((type) => type.name === term.name)) {
    const conditions = [{ id: "type", conditions: [{ name: term.name }] }];
    return {
      kind: "link",
      ...text,
      image: "image-link",
      link: `/${catalogueId}/collections?conditions=${encodeURIComponent(
        JSON.stringify(conditions)
      )}`,
      count: counts.byType[term.name] ?? 0,
    };
  }
  return { kind: "error", message: `Unknown CTA option ${term.name}` };
}

export function toLandingCards(input: ILandingCtaInput): LandingCard[] {
  const { terms, hideEmpty } = chooseTerms(input);
  return terms
    .map((term) => toCard(term, input))
    .filter((card) => !(hideEmpty && card.kind === "link" && !card.count));
}

const CTA_SLOTS = ["cta1", "cta2", "cta3"];

export function ctaQueryFields(columnNames: string[]): string {
  const hasAll = CTA_SLOTS.every((slot) => columnNames.includes(slot));
  return hasAll
    ? CTA_SLOTS.map((slot) => `${slot} {name label definition}`).join(" ")
    : "";
}
