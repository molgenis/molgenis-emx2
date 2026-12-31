import { useState } from "#app";
import type { Selection } from "../utils/selection";

/** The selected cells of the catalogue, shared between the pages of the shop */
export function useSelection() {
  return useState<Selection>("selection", () => ({}));
}
