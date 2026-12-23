import type { IGraphQLFilter } from "../../types/filters";
import type { CountedOption } from "./fetchCounts";
import { buildFilterArg } from "./serializeFilter";

export interface FacetRequest {
  schemaId: string;
  tableId: string;
  /** Ontology columns to count, for example "tags" or "pet.tags" */
  paths: string[];
  filter: IGraphQLFilter;
  signal?: AbortSignal;
}

interface FacetTerm {
  name: string;
  label?: string | null;
  definition?: string | null;
  parent?: string | null;
  count: number;
}

interface QueuedFacet {
  request: FacetRequest;
  resolve: (options: CountedOption[]) => void;
  reject: (error: unknown) => void;
}

type Fetcher = (
  schemaId: string,
  query: string,
  variables: any,
  options?: { signal?: AbortSignal }
) => Promise<any>;

/**
 * Loads ontology filter options with their counts. Facets that are requested at the same moment share
 * one request.
 */
export function createFacetLoader(fetcher: Fetcher) {
  let queue: QueuedFacet[] = [];

  function flush() {
    const batches = new Map<string, QueuedFacet[]>();
    for (const facet of queue) {
      const schemaId = facet.request.schemaId;
      batches.set(schemaId, [...(batches.get(schemaId) ?? []), facet]);
    }
    queue = [];
    batches.forEach((batch) => sendBatch(batch, fetcher));
  }

  return function loadFacet(request: FacetRequest): Promise<CountedOption[]> {
    return new Promise((resolve, reject) => {
      if (queue.length === 0) queueMicrotask(flush);
      queue.push({ request, resolve, reject });
    });
  };
}

async function sendBatch(batch: QueuedFacet[], fetcher: Fetcher) {
  const fields = batch.map(({ request }, index) => {
    const filterArg = buildFilterArg(request.filter, {
      path: request.paths,
    });
    return `f${index}: ${request.tableId}_facet${filterArg} { name label definition parent count }`;
  });
  const signal = abortedWhenAllAre(batch.map(({ request }) => request.signal));

  try {
    const data = await fetcher(
      batch[0]!.request.schemaId,
      `{ ${fields.join(" ")} }`,
      null,
      { signal }
    );
    batch.forEach(({ resolve }, index) =>
      resolve(facetTermsToTree(data?.[`f${index}`] ?? []))
    );
  } catch (error) {
    if (batch.length > 1 && !signal.aborted && isRejectedQuery(error)) {
      batch.forEach((facet) => sendBatch([facet], fetcher));
    } else {
      batch.forEach(({ reject }) => reject(error));
    }
  }
}

/** One invalid facet fails the whole request, a server problem is no reason to send more requests */
function isRejectedQuery(error: unknown): boolean {
  const statusCode = (error as { statusCode?: number } | null)?.statusCode;
  return statusCode !== undefined && statusCode >= 400 && statusCode < 500;
}

function abortedWhenAllAre(signals: (AbortSignal | undefined)[]): AbortSignal {
  const controller = new AbortController();
  const abortIfAllAborted = () => {
    if (signals.every((signal) => signal?.aborted)) controller.abort();
  };
  signals.forEach((signal) =>
    signal?.addEventListener("abort", abortIfAllAborted)
  );
  abortIfAllAborted();
  return controller.signal;
}

export function facetTermsToTree(terms: FacetTerm[]): CountedOption[] {
  const options = new Map<string, CountedOption>(
    terms.map(({ name, label, definition, count }) => [
      name,
      {
        name,
        label: label ?? undefined,
        description: definition ?? undefined,
        count,
        children: [],
      },
    ])
  );
  const roots: CountedOption[] = [];
  for (const { name, parent } of terms) {
    const option = options.get(name)!;
    const parentOption = parent ? options.get(parent) : undefined;
    if (parentOption) {
      parentOption.children!.push(option);
    } else {
      roots.push(option);
    }
  }
  return roots;
}
