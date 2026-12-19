import { afterEach, describe, expect, test, vi } from "vitest";
import { flushPromises, mount } from "@vue/test-utils";
import MolgenisSession from "./MolgenisSession.vue";

const sessionResponse = vi.hoisted(() => ({
  _session: { email: "anonymous" },
  _settings: [{ key: "isOidcEnabled", value: "true" }],
  _manifest: {},
}));

vi.mock("axios", () => ({
  default: {
    post: vi.fn().mockResolvedValue({ data: { data: sessionResponse } }),
  },
}));

afterEach(() => {
  delete (window as { MOLGENIS_BASE_PATH?: string }).MOLGENIS_BASE_PATH;
  vi.restoreAllMocks();
});

describe("MolgenisSession sign-in link", () => {
  test.each([
    ["a path with two parts", "/a/b", "/a/b/_login?redirect="],
    ["the root", "", "/_login?redirect="],
    ["an absent value", undefined, "/_login?redirect="],
  ])("opens the sign-in URL for %s", async (_name, basePath, expected) => {
    if (basePath !== undefined) {
      (window as { MOLGENIS_BASE_PATH?: string }).MOLGENIS_BASE_PATH = basePath;
    }
    const open = vi.spyOn(window, "open").mockImplementation(() => null);

    const wrapper = mount(MolgenisSession);
    await flushPromises();
    await wrapper.findAll("button").at(-1)?.trigger("click");

    expect(open).toHaveBeenCalledWith(
      `${expected}${encodeURIComponent(window.location.href)}`,
      "_self"
    );
  });
});
