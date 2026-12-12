import { MIN_SEARCH_LENGTH } from "./visibleRows";

export type GridMode = "browse" | "search";

const searching = (term: string) => term.trim().length >= MIN_SEARCH_LENGTH;

export function modeAfterSearch(
  before: string,
  after: string,
  mode: GridMode
): GridMode {
  if (!searching(before) && searching(after)) return "search";
  if (before.trim() !== "" && after.trim() === "") return "browse";
  return mode;
}
