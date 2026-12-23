import { describe, it, expect, vi } from "vitest";
import {
  createFacetLoader,
  facetTermsToTree,
} from "../../../app/utils/facetLoader";

const terms = [
  { name: "colors", label: "Colors", parent: null, count: 3 },
  {
    name: "red",
    label: null,
    parent: "colors",
    count: 2,
    definition: "Like blood",
  },
];

const colorsTree = [
  {
    name: "colors",
    label: "Colors",
    count: 3,
    children: [
      {
        name: "red",
        label: undefined,
        description: "Like blood",
        count: 2,
        children: [],
      },
    ],
  },
];

function request(path: string, signal?: AbortSignal) {
  return {
    schemaId: "pet store",
    tableId: "Pet",
    paths: [path],
    filter: {},
    signal,
  };
}

describe("facetTermsToTree", () => {
  it("nests terms below their parent and keeps the order", () => {
    expect(facetTermsToTree(terms)).toEqual(colorsTree);
  });

  it("shows a term as root when its parent is not in the result", () => {
    expect(facetTermsToTree([terms[1]!])).toMatchObject([{ name: "red" }]);
  });
});

describe("createFacetLoader", () => {
  it("sends one query with the paths and the filter", async () => {
    const fetcher = vi.fn().mockResolvedValue({ f0: terms });
    const options = await createFacetLoader(fetcher)({
      schemaId: "pet store",
      tableId: "Order",
      paths: ["tags", "pet.tags"],
      filter: { status: { equals: ["open"] } },
    });

    expect(options).toEqual(colorsTree);
    expect(fetcher).toHaveBeenCalledTimes(1);
    expect(fetcher.mock.calls[0]!.slice(0, 2)).toEqual([
      "pet store",
      '{ f0: Order_facet(path: ["tags", "pet.tags"], filter: {status: {equals: ["open"]}}) { name label definition parent count } }',
    ]);
  });

  it("combines facets that are requested at the same moment", async () => {
    const fetcher = vi.fn().mockResolvedValue({ f0: terms, f1: [] });
    const loadFacet = createFacetLoader(fetcher);

    const results = await Promise.all([
      loadFacet(request("tags")),
      loadFacet(request("kind")),
    ]);

    expect(fetcher).toHaveBeenCalledTimes(1);
    expect(results).toEqual([colorsTree, []]);
  });

  it("still loads the valid facets when the query is rejected", async () => {
    const fetcher = vi.fn(async (_schemaId: string, query: string) => {
      if (query.includes("secret")) {
        throw Object.assign(new Error("no permission"), { statusCode: 400 });
      }
      return { f0: terms };
    });
    const loadFacet = createFacetLoader(fetcher);

    const [tags, secret] = await Promise.allSettled([
      loadFacet(request("tags")),
      loadFacet(request("secret")),
    ]);

    expect(tags).toEqual({ status: "fulfilled", value: colorsTree });
    expect(secret.status).toBe("rejected");
  });

  it("does not send more requests when the server has a problem", async () => {
    const error = Object.assign(new Error("down"), { statusCode: 503 });
    const fetcher = vi.fn().mockRejectedValue(error);
    const loadFacet = createFacetLoader(fetcher);

    const results = await Promise.allSettled([
      loadFacet(request("tags")),
      loadFacet(request("kind")),
    ]);

    expect(results.map(({ status }) => status)).toEqual([
      "rejected",
      "rejected",
    ]);
    expect(fetcher).toHaveBeenCalledTimes(1);
  });

  it("aborts a shared request only when all its facets are aborted", async () => {
    const fetcher = vi.fn((..._args: any[]) => new Promise(() => {}));
    const loadFacet = createFacetLoader(fetcher);
    const first = new AbortController();
    const second = new AbortController();
    loadFacet(request("tags", first.signal));
    loadFacet(request("kind", second.signal));
    await Promise.resolve();
    const { signal } = fetcher.mock.calls[0]![3];

    first.abort();
    expect(signal.aborted).toBe(false);
    second.abort();
    expect(signal.aborted).toBe(true);
  });
});
