import { useState } from "#app";
import type { Selection } from "../utils/selection";

const STORAGE_KEY = "lifelines-selection-during-sign-in";

/** The selected cells of the catalogue, shared between the pages of the shop */
export function useSelection() {
  return useState<Selection>("selection", () => ({}));
}

/**
 * Keeps the selection while the user leaves the app for single sign-on.
 * Not in session storage, because that is cleared on app start (clearSession.client.ts).
 */
export function storeSelection(selection: Selection) {
  localStorage.setItem(STORAGE_KEY, JSON.stringify(selection));
}

/** Returns the stored selection once, so that it does not come back on a later visit */
export function takeStoredSelection(): Selection | undefined {
  const stored = localStorage.getItem(STORAGE_KEY);
  localStorage.removeItem(STORAGE_KEY);
  return stored ? JSON.parse(stored) : undefined;
}
