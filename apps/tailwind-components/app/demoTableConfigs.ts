import type { ITableConfig } from "../types/recordConfig";

export const tableConfigs: Record<string, ITableConfig> = {
  Collections: {
    columns: {
      subpopulations: { route: "subpopulations" },
      collectionEvents: { route: "collection-events" },
    },
  },
};
