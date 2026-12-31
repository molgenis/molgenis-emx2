import type {
  columnValue,
  IColumn,
  IRefColumn,
} from "../../metadata-utils/src/types";

export type Resp<T> = {
  data: Record<string, T[]>;
};
export interface MgError {
  message: string;
  statusCode: number;
  data: { errors: { message: string }[] };
}

export interface Schema {
  id: string;
  label: string;
  description: string;
}
export interface INode {
  name: string;
  description?: string;
}

export interface IValueLabel {
  value: any;
  label?: string;
}

export interface ITreeNode extends INode {
  parent?: string;
  label?: string;
  children: ITreeNode[];
}

export interface ITreeNodeState extends ITreeNode {
  /* if a node should be shown, used for search filter */
  visible?: boolean;
  /* label will be shown if provided instead of name */
  label?: string;
  /* code from a code system */
  code?: string;
  /* code system if provided */
  codesystem?: string;
  /* uri where the code comes from */
  uri?: string;
  /* if a node is selected, intermediate or unselected*/
  selected?: SelectionState; //'unselected','selected','intermediate'
  /* if a node should be shown expanded */
  expanded?: boolean;
  /* helper to quickly navigate to parent node */
  parent?: string;
  /* helper to quickly navigate to parent node */
  parentNode?: ITreeNodeState;
  /* extension of children */
  children: ITreeNodeState[];
  /* if a node is selectable */
  selectable: boolean;
  /* pagination: current offset for loading more children */
  loadMoreOffset?: number;
  /* pagination: total count of children available */
  loadMoreTotal?: number;
  /* pagination: whether there are more children to load */
  loadMoreHasMore?: boolean;
  /* whether this node is showing all children (bypassing search filter) */
  showingAll?: boolean;
  unfilteredTotal?: number;
  hiddenByCount?: boolean;
}

export type SelectionState = "selected" | "intermediate" | "unselected";

export interface IOntologyTreeItem {
  name: string;
  label?: string;
  definition?: string;
  order?: number;
  code?: string;
  ontologyTermURI?: string;
  parent?: IOntologyTreeItem;
  children?: IOntologyTreeItem[];
}

export interface IOntologyTerm {
  name: string;
  label?: string;
  definition?: string;
  order?: number;
  parent?: { name: string } | null;
}

export type ButtonType =
  | "primary"
  | "secondary"
  | "tertiary"
  | "text"
  | "outline"
  | "filterWell"
  | "tab"
  | "inline";

export interface TabItem {
  id: string;
  label: string;
  /** Makes the tab a link to this page. */
  to?: string;
}

export type ButtonSize = "tiny" | "small" | "medium" | "large";

export type ButtonIconPosition = "left" | "right";

export type ThemeMode = "light" | "dark";

export type INotificationType =
  | "light"
  | "dark"
  | "success"
  | "error"
  | "warning"
  | "info";

export type sortDirection = "ASC" | "DESC";
export interface ITableSettings {
  page: number;
  pageSize: number;
  orderby: {
    column: string;
    direction: sortDirection;
  };
  orderedColumns?: ColumnOrderItem[];
  search?: string;
}

export interface ColumnOrderItem {
  id: string;
  visible: boolean;
}

export interface TableColumn {
  column: IColumn;
  visible: boolean;
}

export interface ISectionField {
  meta: IColumn;
  value: any;
}

export interface ISection {
  meta: IColumn;
  fields: ISectionField[];
}

export interface IFile {
  id?: string;
  size?: number;
  filename?: string;
  extension?: string;
  url?: string;
}

export interface IDocumentation {
  name: string;
  description?: string;
  url?: string;
  file?: IFile;
}

export interface IRadioOptionsData {
  value: columnValue;
  label?: string;
  checked?: boolean | undefined;
}

export interface IInputProps {
  id: string;
  placeholder?: string;
  describedBy?: string;
  invalid?: boolean;
  valid?: boolean | undefined;
  disabled?: boolean | undefined;
}

export interface ISession {
  email: string;
  admin: boolean;
  schemas?: Schema[];
  token?: string;
}
export interface ITablePermission {
  name: string;
  id: string;
  canView: boolean;
  canInsert: boolean;
  canUpdate: boolean;
  canDelete: boolean;
  isRowLevel: boolean;
}

export interface RefPayload {
  metadata: IRefColumn;
  data: columnValue;
}

export interface ColumnPayload {
  metadata: IColumn;
  data: columnValue;
}

export interface ListPayload {
  metadata: IColumn;
  data: columnValue[];
}

export type cellPayload = ColumnPayload | RefPayload | ListPayload;

export interface Section {
  heading: string;
  fields: {
    key: string;
    value: columnValue;
    metadata: IColumn;
  }[];
}

export interface Crumb {
  url: string;
  label: string;
}
/**
 * - spaLink: route inside the ui app, navigated client-side
 * - internalPageLink: page on this server outside the ui app, prefixed with the app base path
 * - externalLink: absolute URL, used as is
 */
export const LINK_TYPES = [
  "spaLink",
  "internalPageLink",
  "externalLink",
] as const;
export type LinkType = (typeof LINK_TYPES)[number];

export interface Link {
  location: string;
  linkType?: LinkType;
}
export interface MenuItem extends Link {
  label: string;
  role?: string;
  key?: string;
  submenu?: Menu;
}

export type Menu = MenuItem[];
export interface Settings {
  [key: string]: unknown;
}
export interface SystemSettings extends Settings {
  isOidcEnabled: boolean;
}

export interface SchemaPermission {
  name: string;
  permissions: TablePermission[];
}

/**
 * What the signed in user may do in one schema.
 * schemaRoles is only filled for users who can manage the schema.
 */
export interface ISchemaPermissions {
  admin: boolean;
  roles: string[];
  tablePermissions: ITablePermission[];
  schemaRoles: SchemaPermission[];
}

export interface TablePermission {
  table: string;
  isRowLevel: boolean;
  insert: boolean;
  update: boolean;
  delete: boolean;
  select: boolean;
}

export interface RowActionItem {
  label: string;
  icon: string;
  opensDialog?: boolean;
  onSelect: () => void;
}
