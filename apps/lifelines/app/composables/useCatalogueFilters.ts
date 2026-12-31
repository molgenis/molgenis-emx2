import { useState } from "#app";
import {
  emptyParticipantFilters,
  type ParticipantFilters,
} from "../utils/participantFilters";

/** The filters of the catalogue that are stored in an order */
export function useCatalogueFilters() {
  return {
    filters: useState<ParticipantFilters>(
      "participant-filters",
      emptyParticipantFilters
    ),
    hiddenAssessmentIds: useState<number[]>("hidden-assessments", () => []),
  };
}
