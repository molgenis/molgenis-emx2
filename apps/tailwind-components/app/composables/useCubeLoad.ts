import { onBeforeUnmount, ref, shallowRef, watch } from "vue";

export type CubeQuery = (
  query: string,
  signal: AbortSignal
) => Promise<unknown>;
export type AskCube = (
  queries: Record<string, string>
) => Promise<Record<string, unknown>>;

export interface ICubeLogEntry {
  query: string;
  response: string;
}

function describeError(reason: unknown): string {
  return reason instanceof Error ? reason.message : String(reason);
}

export function useCubeLoad<T>(query: () => CubeQuery) {
  const data = shallowRef<T | null>(null);
  const error = ref<string | null>(null);
  const loading = ref(false);
  const log = ref<ICubeLogEntry[]>([]);
  let controller: AbortController | null = null;

  onBeforeUnmount(() => controller?.abort());

  async function run(work: (ask: AskCube) => Promise<T>) {
    controller?.abort();
    const own = new AbortController();
    controller = own;
    loading.value = true;
    const entries: ICubeLogEntry[] = [];
    const sent = new Map<string, Promise<unknown>>();

    const askOne = (text: string) => {
      let known = sent.get(text);
      if (!known) {
        const entry = { query: text, response: "" };
        entries.push(entry);
        known = query()(text, own.signal).then(
          (result) => {
            entry.response = JSON.stringify(result, null, 2);
            return result;
          },
          (reason) => {
            entry.response = describeError(reason);
            throw reason;
          }
        );
        sent.set(text, known);
      }
      return known;
    };

    const ask: AskCube = async (queries) => {
      const results = await Promise.allSettled(
        Object.values(queries).map(askOne)
      );
      const responses: Record<string, unknown> = {};
      Object.keys(queries).forEach((name, i) => {
        const result = results[i];
        if (result?.status === "rejected") throw result.reason;
        responses[name] = result?.value;
      });
      return responses;
    };

    try {
      const next = await work(ask);
      if (own.signal.aborted) return;
      data.value = next;
      error.value = null;
    } catch (reason) {
      if (own.signal.aborted) return;
      console.error("Cube query failed", reason);
      data.value = null;
      error.value = describeError(reason);
    } finally {
      if (!own.signal.aborted) {
        loading.value = false;
        log.value = entries;
      }
    }
  }

  return { data, error, loading, log, run };
}

export function watchCube(
  dataKey: () => string,
  state: () => unknown,
  offsets: () => number[],
  reset: () => void,
  load: (offsets: number[]) => void
) {
  let loadedData: string | null = null;
  let loadedKey: string | null = null;
  watch(
    [dataKey, () => JSON.stringify([state(), offsets()])],
    () => {
      const changed = loadedData !== null && loadedData !== dataKey();
      loadedData = dataKey();
      if (changed) reset();
      const used = changed ? offsets().map(() => 0) : offsets();
      const key = JSON.stringify([dataKey(), state(), used]);
      if (key === loadedKey) return;
      loadedKey = key;
      load(used);
    },
    { immediate: true }
  );
}
