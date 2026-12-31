import { describe, it, expect, vi, afterEach } from "vitest";
import { useUpdateTimer } from "../../../../app/composables/variableGrid/useUpdateTimer";

afterEach(() => vi.unstubAllGlobals());

describe("useUpdateTimer", () => {
  it("reports the time from the mark to the frame after the update", async () => {
    const now = vi.spyOn(performance, "now");
    now.mockReturnValueOnce(1000);
    const { ms, mark, settle } = useUpdateTimer();
    now.mockReturnValueOnce(2000);
    mark();
    vi.stubGlobal("requestAnimationFrame", (cb: () => void) => cb());
    now.mockReturnValueOnce(2243.4);
    await settle();
    expect(ms.value).toBe(243);
    now.mockRestore();
  });

  it("has no reading before the first update", () => {
    expect(useUpdateTimer().ms.value).toBeUndefined();
  });
});
