import { ref, watch, type Ref } from "vue";
import type {
  CountFunction,
  ICountResult,
  IFacetSelection,
} from "../../../types/variableGrid";

export function useGridCounts(
  countFunction: Ref<CountFunction>,
  facets: Ref<IFacetSelection>
) {
  const counts = ref<ICountResult>();
  const loading = ref(false);
  const error = ref("");
  let latest = 0;

  watch(
    countFunction,
    () => {
      counts.value = undefined;
    },
    { flush: "sync" }
  );
  watch(
    [countFunction, facets],
    async () => {
      const mine = ++latest;
      loading.value = true;
      error.value = "";
      try {
        const result = await countFunction.value(facets.value);
        if (mine === latest) counts.value = result;
      } catch (e) {
        console.error(e);
        if (mine === latest) error.value = "The counts could not be loaded.";
      } finally {
        if (mine === latest) loading.value = false;
      }
    },
    { immediate: true }
  );

  return { counts, loading, error };
}
