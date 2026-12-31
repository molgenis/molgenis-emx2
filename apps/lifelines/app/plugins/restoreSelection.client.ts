import { defineNuxtPlugin } from "#app";
import { takeStoredSelection, useSelection } from "../composables/useSelection";

export default defineNuxtPlugin(() => {
  const stored = takeStoredSelection();
  if (stored) {
    useSelection().value = stored;
  }
});
