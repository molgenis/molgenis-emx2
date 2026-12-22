import type {
  ICatalogueSettings,
  IOntologyNode,
} from "../../interfaces/catalogue";

type CtaSlots = Pick<ICatalogueSettings, "cta1" | "cta2" | "cta3">;
type SettingsRow = CtaSlots & { catalogue: { id: string } };

export interface ILandingCtaInput {
  catalogueId: string;
  own?: CtaSlots;
  main?: CtaSlots;
  resourceTypes: Pick<IOntologyNode, "name">[];
  rwdTypes: Pick<IOntologyNode, "name">[];
  counts: {
    collections: number;
    networks: number;
    variables: number;
    byType: Record<string, number>;
    byRwdType: Record<string, number>;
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
  if (mainTerms.length)
    return { terms: mainTerms, hideEmpty: !input.singleMode };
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
  const filtered = (filterId: string, count: Record<string, number>) => ({
    kind: "link" as const,
    ...text,
    image: "image-link",
    link: `/${catalogueId}/collections?conditions=${encodeURIComponent(
      JSON.stringify([{ id: filterId, conditions: [{ name: term.name }] }])
    )}`,
    count: count[term.name] ?? 0,
  });
  if (input.resourceTypes.some((type) => type.name === term.name)) {
    return filtered("type", counts.byType);
  }
  if (input.rwdTypes.some((type) => type.name === term.name)) {
    return filtered("rwdType", counts.byRwdType);
  }
  return { kind: "error", message: `Unknown CTA option ${term.name}` };
}

export function toLandingCards(input: ILandingCtaInput): LandingCard[] {
  const { terms, hideEmpty } = chooseTerms(input);
  return terms
    .map((term) => toCard(term, input))
    .filter((card) => !(hideEmpty && card.kind === "link" && !card.count));
}

export function pickMainSettings(rows: SettingsRow[]): CtaSlots | undefined {
  const first = [...rows].sort((a, b) =>
    a.catalogue.id < b.catalogue.id
      ? -1
      : a.catalogue.id > b.catalogue.id
      ? 1
      : 0
  )[0];
  return first && { cta1: first.cta1, cta2: first.cta2, cta3: first.cta3 };
}
