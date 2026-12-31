import { defineNuxtPlugin } from "#app";
import { takeStoredCatalogueState } from "../composables/catalogueStorage";
import { useCatalogueFilters } from "../composables/useCatalogueFilters";
import { useSelection } from "../composables/useSelection";

export default defineNuxtPlugin(() => {
  const stored = takeStoredCatalogueState();
  if (stored) {
    const { filters, hiddenAssessmentIds } = useCatalogueFilters();
    useSelection().value = stored.selection;
    filters.value = stored.filters;
    hiddenAssessmentIds.value = stored.hiddenAssessmentIds;
  }
});
