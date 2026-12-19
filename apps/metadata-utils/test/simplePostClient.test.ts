import { afterEach, describe, expect, it, vi } from "vitest";
import { simplePostClient } from "../src/simplePostClient";

function stubRequest() {
  const open = vi.fn();
  class FakeRequest {
    responseText = '{"data":{"ok":true}}';
    open = open;
    send = vi.fn();
  }
  vi.stubGlobal("XMLHttpRequest", FakeRequest);
  return open;
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("simplePostClient", () => {
  it.each([
    ["a path with two parts", "/a/b", "/pet store/graphql"],
    ["the root", "", "/pet store/graphql"],
    ["an absent value", undefined, "/pet store/graphql"],
  ])("posts to the schema under %s", (_name, basePath, expected) => {
    vi.stubGlobal("window", { MOLGENIS_BASE_PATH: basePath });
    const open = stubRequest();
    simplePostClient("{x}", {}, "pet store");
    const expectedUrl = (basePath ?? "") + expected;
    expect(open).toHaveBeenCalledWith("POST", expectedUrl, false);
  });

  it("posts to the relative graphql URL without a schema", () => {
    vi.stubGlobal("window", { MOLGENIS_BASE_PATH: "/a/b" });
    const open = stubRequest();
    simplePostClient("{x}", {});
    expect(open).toHaveBeenCalledWith("POST", "graphql", false);
  });
});
