import type { ParticipantFilters } from "../utils/participantFilters";
import type { Selection } from "../utils/selection";

const STORAGE_KEY = "lifelines-catalogue-during-sign-in";

export interface CatalogueState {
  selection: Selection;
  filters: ParticipantFilters;
  hiddenAssessmentIds: number[];
}

/**
 * Keeps the selection and filters while the user leaves the app for single sign-on.
 * Not in session storage, because that is cleared on app start (clearSession.client.ts).
 */
export function storeCatalogueState(state: CatalogueState) {
  localStorage.setItem(STORAGE_KEY, JSON.stringify(state));
}

/** Returns the stored state once, so that it does not come back on a later visit */
export function takeStoredCatalogueState(): CatalogueState | undefined {
  const stored = localStorage.getItem(STORAGE_KEY);
  localStorage.removeItem(STORAGE_KEY);
  return stored ? JSON.parse(stored) : undefined;
}
