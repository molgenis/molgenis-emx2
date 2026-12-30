import type {
  IHeaders,
  ISections,
  IHeadings,
  IParagraphs,
  IUnorderedLists,
  IOrderedLists,
  IImages,
  INavigationCards,
  IDeveloperPages,
  IConfigurablePages,
  IBlockOrders,
  IBlocks,
  IComponentOrders,
  IComponents,
  IFile,
  IFiles,
  IFileLists,
  IStatisticalCharts,
  IStatisticalChartData,
  IDataHighlights,
  IDashboards,
} from "./cms.ts";

import type { ITableMetaData } from "../../metadata-utils/src/types.js";

export interface IHeadersExtended extends IHeaders {
  image?: IFile;
}

export interface IPageComponent
  extends IHeadersExtended,
    ISections,
    IHeadings,
    IParagraphs,
    IUnorderedLists,
    IOrderedLists,
    IImages,
    IFiles,
    IFileLists,
    INavigationCards,
    IStatisticalCharts,
    IDataHighlights,
    IDashboards {}

export interface IContainerMetadata {
  page: IDeveloperPages | IConfigurablePages;
  metadata?: ITableMetaData[];
}

export type ICmsJsFetchPriority = "high" | "low" | "auto";
export type ICmsWidths = "small" | "medium" | "large" | "full";

export interface FetchGraphqlBody {
  status?: string;
  message: string;
}

export interface FetchGraphqlResponse {
  data?: {
    BlockOrders?: IBlockOrders[];
    Blocks?: IBlocks[];
    ComponentOrders?: IComponentOrders[];
    Components?: IComponents[];
    ChartData?: IStatisticalChartData[];
  };
  errors?: FetchGraphqlBody[];
}

export interface ICmsOrder {
  id: string;
  order: number;
}
export interface ICmsOrderWithBlockId {
  id: string;
  order: number;
  block: {
    id: string;
    mg_tableclass: string;
  };
}
export type ICmsPageTypes = "ConfigurablePage" | "DeveloperPage";

export interface IDraggingInfo {
  dragging: boolean;
  action: "create" | "move";
  componentName: string;
  componentType: string;
  moveOrderId?: string;
  parentId?: string;
}

export interface IDeleteContainerStatus {
  wasDeleted: boolean;
  error?: string | undefined;
}
