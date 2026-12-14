import { afterEach, describe, expect, it, vi } from "vitest";
import type { ICubePanel } from "../../../tailwind-components/types/cube";
import { cubeQuery, decodePanels, encodePanels } from "../../app/util/cube";

const panels: ICubePanel[] = [
  {
    id: "p1",
    kind: "chart",
    dimension: { rootTableId: "Collections", path: ["status"] },
    view: "chart",
    drill: [],
    selected: ["Active", null],
  },
  {
    id: "p2",
    kind: "pivot",
    rows: { rootTableId: "Collections", path: ["design"] },
    columns: { rootTableId: "Collections", path: ["countries"] },
    expanded: [],
    selected: { rows: [], columns: ["Netherlands"] },
  },
];

describe("panels in the URL", () => {
  it("round-trips every panel, including a null selection", () => {
    expect(decodePanels(encodePanels(panels))).toEqual(panels);
  });

  it("drops the key when no panel is left", () => {
    expect(encodePanels([])).toBeUndefined();
  });

  it.each([undefined, "", "{not json", '{"id":"p1"}', ["a", "b"]])(
    "opens empty for %j",
    (raw) => {
      vi.spyOn(console, "error").mockImplementation(() => {});
      expect(decodePanels(raw)).toEqual([]);
    }
  );
});

describe("cubeQuery", () => {
  afterEach(() => vi.unstubAllGlobals());

  it("posts the query to the schema's graphql API and returns its data", async () => {
    const fetch = vi.fn().mockResolvedValue({ data: { Collections_cube: [] } });
    vi.stubGlobal("$fetch", fetch);
    const signal = new AbortController().signal;

    const result = await cubeQuery("catalogue-demo")("{x}", signal);

    expect(result).toEqual({ Collections_cube: [] });
    expect(fetch).toHaveBeenCalledWith("/catalogue-demo/api/graphql", {
      method: "POST",
      body: { query: "{x}" },
      signal,
    });
  });

  it("rejects when the signal aborts while the request is in flight", async () => {
    vi.stubGlobal(
      "$fetch",
      (_url: string, options: { signal: AbortSignal }) =>
        new Promise((_resolve, reject) =>
          options.signal.addEventListener("abort", () =>
            reject(new Error("aborted"))
          )
        )
    );
    const controller = new AbortController();

    const pending = cubeQuery("catalogue-demo")("{x}", controller.signal);
    controller.abort();

    await expect(pending).rejects.toThrow("aborted");
  });

  it("throws the backend's message when the response holds errors", async () => {
    vi.stubGlobal(
      "$fetch",
      vi.fn().mockResolvedValue({ errors: [{ message: "Query timed out" }] })
    );

    await expect(
      cubeQuery("catalogue-demo")("{x}", new AbortController().signal)
    ).rejects.toThrow("Query timed out");
  });
});
