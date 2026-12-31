import { beforeEach, describe, expect, it } from "vitest";
import {
  storeCatalogueState,
  takeStoredCatalogueState,
} from "../../../app/composables/catalogueStorage";
import { emptyParticipantFilters } from "../../../app/utils/participantFilters";

describe("catalogue state during single sign-on", () => {
  beforeEach(() => localStorage.clear());

  it("returns the stored state only once", () => {
    const state = {
      selection: { 7: [1, 2] },
      filters: { ...emptyParticipantFilters(), gender: ["Female"] },
      hiddenAssessmentIds: [3],
    };
    storeCatalogueState(state);
    expect(takeStoredCatalogueState()).toEqual(state);
    expect(takeStoredCatalogueState()).toBeUndefined();
  });

  it("returns nothing when no state was stored", () => {
    expect(takeStoredCatalogueState()).toBeUndefined();
  });
});
