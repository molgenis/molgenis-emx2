import { onMounted, ref, watch } from "vue";
import { dashboardTableLink } from "../utils/dashboard/explorer";
import { loadDimensionPaths } from "../utils/dashboard/dimensionNodes";
import fetchGraphql from "./fetchGraphql";
import fetchMetadata from "./fetchMetadata";

export function useDashboardSource(schemaId: () => string) {
  const rootTables = ref<{ id: string; label: string }[]>([]);
  const error = ref<string | null>(null);

  async function loadRootTables(schema: string) {
    rootTables.value = [];
    error.value = null;
    try {
      const metadata = await fetchMetadata(schema);
      if (schema !== schemaId()) return;
      rootTables.value = metadata.tables
        .filter((table) => table.tableType === "DATA")
        .map((table) => ({ id: table.id, label: table.label ?? table.id }));
    } catch (reason) {
      console.error(`Could not load the tables of ${schema}`, reason);
      if (schema !== schemaId()) return;
      error.value = `Could not load the tables of ${schema}.`;
    }
  }

  onMounted(() => watch(schemaId, loadRootTables, { immediate: true }));

  return {
    rootTables,
    error,
    query: (text: string, signal: AbortSignal) =>
      fetchGraphql(schemaId(), text, {}, { signal }),
    loadPaths: (rootTableId: string) =>
      loadDimensionPaths(schemaId(), rootTableId),
    tableLink: (tableId: string, linkedSchemaId?: string) =>
      dashboardTableLink(schemaId(), tableId, linkedSchemaId),
  };
}
