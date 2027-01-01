import type { IInputValueLabel } from "../../metadata-utils/src/types";

export interface IListboxOption extends IInputValueLabel {
  secondary?: string;
  description?: string;
}

export interface IInternalListboxOption<T> {
  item: T;
  value: IInputValueLabel["value"];
  label: string;
  secondary?: string;
  description?: string;
  index: number;
  elemId: string;
}

export interface IListboxLiRef {
  li: HTMLLIElement;
}
