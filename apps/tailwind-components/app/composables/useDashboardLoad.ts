import { onBeforeUnmount, ref, shallowRef, watch } from "vue";

export type GroupByQuery = (
  query: string,
  signal: AbortSignal
) => Promise<unknown>;
export type AskGroupBy = (
  queries: Record<string, string>
) => Promise<Record<string, unknown>>;

export interface IGroupByLogEntry {
  query: string;
  response: string;
}

export function describeError(reason: unknown): string {
  return reason instanceof Error ? reason.message : String(reason);
}

export function useDashboardLoad<T>(query: () => GroupByQuery) {
  const data = shallowRef<T | null>(null);
  const error = ref<string | null>(null);
  const loading = ref(false);
  const log = ref<IGroupByLogEntry[]>([]);
  let controller: AbortController | null = null;

  onBeforeUnmount(() => controller?.abort());

  async function run(work: (ask: AskGroupBy) => Promise<T>) {
    controller?.abort();
    const own = new AbortController();
    controller = own;
    loading.value = true;
    const entries: IGroupByLogEntry[] = [];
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

    const ask: AskGroupBy = async (queries) => {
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
      console.error("The dashboard query failed", reason);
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

export function watchDashboardLoad(
  dataKey: () => string,
  state: () => unknown,
  reset: () => void,
  load: () => void
) {
  let loadedData: string | null = null;
  let loadedKey: string | null = null;
  watch(
    [dataKey, () => JSON.stringify(state())],
    () => {
      if (loadedData !== null && loadedData !== dataKey()) reset();
      loadedData = dataKey();
      const key = JSON.stringify([dataKey(), state()]);
      if (key === loadedKey) return;
      loadedKey = key;
      load();
    },
    { immediate: true }
  );
}
