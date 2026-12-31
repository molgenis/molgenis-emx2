import { beforeEach, describe, expect, it, vi } from "vitest";

const fetchMock = vi.fn();
vi.stubGlobal("$fetch", fetchMock);

beforeEach(() => {
  vi.resetModules();
  fetchMock.mockReset();
  vi.spyOn(console, "error").mockImplementation(() => {});
});

async function loadModule() {
  const { default: fetchMetadata } = await import(
    "../../../app/composables/fetchMetadata"
  );
  return fetchMetadata;
}

describe("fetchMetadata", () => {
  it("sends one request for callers that ask for the same schema at once", async () => {
    const fetchMetadata = await loadModule();
    fetchMock.mockResolvedValue({ data: { _schema: { id: "pet store" } } });

    const results = await Promise.all([
      fetchMetadata("pet store"),
      fetchMetadata("pet store"),
      fetchMetadata("pet store"),
    ]);

    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(results.map((schema) => schema.id)).toEqual([
      "pet store",
      "pet store",
      "pet store",
    ]);
  });

  it("asks again after a failed request", async () => {
    const fetchMetadata = await loadModule();
    fetchMock.mockRejectedValueOnce(new Error("no access"));
    fetchMock.mockResolvedValueOnce({ data: { _schema: { id: "pet store" } } });

    await expect(fetchMetadata("pet store")).rejects.toBeDefined();
    const schema = await fetchMetadata("pet store");

    expect(schema.id).toBe("pet store");
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });
});
