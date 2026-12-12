import { describe, it, expect } from "vitest";
import { modeAfterSearch } from "../../../../app/utils/variableGrid/searchMode";

describe("modeAfterSearch", () => {
  it.each([
    [
      "typing from browse goes to search results",
      "",
      "abc",
      "browse",
      "search",
    ],
    ["clearing goes back to browse", "abc", "", "search", "browse"],
    ["a short term changes nothing", "", "ab", "browse", "browse"],
    [
      "a longer term in search results stays",
      "abc",
      "abcd",
      "search",
      "search",
    ],
    [
      "a manual browse choice survives more typing",
      "abc",
      "abcd",
      "browse",
      "browse",
    ],
    ["clearing in browse stays in browse", "abc", "", "browse", "browse"],
  ] as const)("%s", (_case, before, after, mode, expected) => {
    expect(modeAfterSearch(before, after, mode)).toBe(expected);
  });
});
