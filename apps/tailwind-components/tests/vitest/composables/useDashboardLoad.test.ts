import { flushPromises, mount } from "@vue/test-utils";
import { afterEach, describe, expect, it, vi } from "vitest";
import { defineComponent } from "vue";
import {
  useDashboardLoad,
  type GroupByQuery,
} from "../../../app/composables/useDashboardLoad";

function host(query: GroupByQuery) {
  let loaded!: ReturnType<typeof useDashboardLoad<string>>;
  const wrapper = mount(
    defineComponent({
      setup() {
        loaded = useDashboardLoad<string>(() => query);
        return () => null;
      },
    })
  );
  return { loaded, wrapper };
}

afterEach(() => vi.restoreAllMocks());

describe("useDashboardLoad", () => {
  it("answers each name with its response, sends a repeated query once, and logs what was sent", async () => {
    const sent: string[] = [];
    const { loaded } = host(async (text) => {
      sent.push(text);
      return `answer to ${text}`;
    });
    await loaded.run(async (ask) => {
      const first = await ask({ one: "q1", again: "q1", two: "q2" });
      return [first.one, first.again, first.two].join(" | ");
    });
    expect(loaded.data.value).toBe(
      "answer to q1 | answer to q1 | answer to q2"
    );
    expect(sent).toEqual(["q1", "q2"]);
    expect(loaded.log.value.map((entry) => entry.query)).toEqual(["q1", "q2"]);
    expect(loaded.loading.value).toBe(false);
  });

  it("keeps the failing query's message and every other response in the log, and clears the data", async () => {
    vi.spyOn(console, "error").mockImplementation(() => {});
    const { loaded } = host(async (text) => {
      if (text === "bad") throw new Error("Query timed out after 10 s");
      return "fine";
    });
    await loaded.run(async () => "earlier");
    await loaded.run(
      async (ask) => (await ask({ a: "good", b: "bad" })).a as string
    );
    expect(loaded.error.value).toBe("Query timed out after 10 s");
    expect(loaded.data.value).toBeNull();
    expect(loaded.log.value).toEqual([
      { query: "good", response: JSON.stringify("fine", null, 2) },
      { query: "bad", response: "Query timed out after 10 s" },
    ]);
  });

  it("aborts the run in flight when a new one starts and drops its late response without an error", async () => {
    const calls: { signal: AbortSignal; resolve: (v: unknown) => void }[] = [];
    const { loaded } = host(
      (_text, signal) =>
        new Promise((resolve, reject) => {
          calls.push({ signal, resolve });
          signal.addEventListener("abort", () =>
            reject(new DOMException("aborted", "AbortError"))
          );
        })
    );
    const first = loaded.run(
      async (ask) => (await ask({ a: "q" })).a as string
    );
    const second = loaded.run(
      async (ask) => (await ask({ a: "q" })).a as string
    );
    expect(calls.map((call) => call.signal.aborted)).toEqual([true, false]);
    calls[1]!.resolve("new");
    await Promise.all([first, second]);
    expect(loaded.data.value).toBe("new");
    expect(loaded.error.value).toBeNull();
    expect(loaded.loading.value).toBe(false);
  });

  it("aborts the run in flight when the component unmounts", async () => {
    let signal: AbortSignal | undefined;
    const { loaded, wrapper } = host((_text, given) => {
      signal = given;
      return new Promise(() => {});
    });
    void loaded.run(async (ask) => (await ask({ a: "q" })).a as string);
    await flushPromises();
    wrapper.unmount();
    expect(signal?.aborted).toBe(true);
  });
});
