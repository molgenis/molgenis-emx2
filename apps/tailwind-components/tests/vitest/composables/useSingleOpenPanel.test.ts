import { describe, it, expect } from "vitest";
import { useSingleOpenPanel } from "../../../app/composables/useSingleOpenPanel";

type Panel = "variable" | "cart";

describe("useSingleOpenPanel", () => {
  it("opens one panel and closes the other", () => {
    const { open, show } = useSingleOpenPanel<Panel>();
    show("variable");
    show("cart");
    expect(open.value).toBe("cart");
  });

  it("ignores the late close of a panel that another panel replaced", () => {
    const { open, show, close } = useSingleOpenPanel<Panel>();
    show("variable");
    show("cart");
    close("variable");
    expect(open.value).toBe("cart");
  });

  it("closes the open panel", () => {
    const { open, show, close } = useSingleOpenPanel<Panel>();
    show("cart");
    close("cart");
    expect(open.value).toBeUndefined();
  });
});
