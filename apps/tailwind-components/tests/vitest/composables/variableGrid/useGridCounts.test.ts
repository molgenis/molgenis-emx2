import { describe, it, expect, vi } from "vitest";
import { nextTick, ref } from "vue";
import { useGridCounts } from "../../../../app/composables/variableGrid/useGridCounts";
import type {
  CountFunction,
  ICountResult,
  IFacetSelection,
} from "../../../../types/variableGrid";

const result = (n: number): ICountResult => ({
  total: { kind: "count", n },
  cells: new Map(),
});
const none: IFacetSelection = { sex: [], subpopulations: [] };

function deferred() {
  let resolve!: (r: ICountResult) => void;
  const promise = new Promise<ICountResult>((r) => (resolve = r));
  return { promise, resolve };
}

describe("useGridCounts", () => {
  it("is loading with no counts until the first result arrives", async () => {
    const first = deferred();
    const { counts, loading } = useGridCounts(
      ref<CountFunction>(() => first.promise),
      ref(none)
    );
    expect(counts.value).toBeUndefined();
    expect(loading.value).toBe(true);
    first.resolve(result(5));
    await first.promise;
    await nextTick();
    expect(counts.value).toEqual(result(5));
    expect(loading.value).toBe(false);
  });

  it("keeps the last counts while a new selection loads and ignores a stale answer", async () => {
    const calls = [deferred(), deferred(), deferred()];
    let call = 0;
    const facets = ref<IFacetSelection>(none);
    const { counts, loading } = useGridCounts(
      ref<CountFunction>(() => calls[call++]!.promise),
      facets
    );
    calls[0]!.resolve(result(1));
    await calls[0]!.promise;
    await nextTick();

    facets.value = { sex: ["male"], subpopulations: [] };
    await nextTick();
    facets.value = { sex: ["female"], subpopulations: [] };
    await nextTick();
    expect(counts.value).toEqual(result(1));
    expect(loading.value).toBe(true);

    calls[2]!.resolve(result(3));
    await calls[2]!.promise;
    calls[1]!.resolve(result(2));
    await calls[1]!.promise;
    await nextTick();
    expect(counts.value).toEqual(result(3));
    expect(loading.value).toBe(false);
  });

  it("drops the counts when the count function is replaced", async () => {
    const countFunction = ref<CountFunction>(async () => result(1));
    const { counts } = useGridCounts(countFunction, ref(none));
    await vi.waitFor(() => expect(counts.value).toEqual(result(1)));
    const next = deferred();
    countFunction.value = () => next.promise;
    expect(counts.value).toBeUndefined();
  });

  it("reports a failed count and stops loading", async () => {
    const spy = vi.spyOn(console, "error").mockImplementation(() => {});
    const { counts, loading, error } = useGridCounts(
      ref<CountFunction>(async () => {
        throw new Error("boom");
      }),
      ref(none)
    );
    await vi.waitFor(() => expect(loading.value).toBe(false));
    expect(error.value).toBe("The counts could not be loaded.");
    expect(counts.value).toBeUndefined();
    spy.mockRestore();
  });
});
