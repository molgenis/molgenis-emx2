import type { TableConfig } from "../types/recordConfig";

export const tableConfigs: Record<string, TableConfig> = {
  Collections: {
    columns: {
      subpopulations: { route: "subpopulations" },
      collectionEvents: { route: "collection-events" },
    },
  },
};
