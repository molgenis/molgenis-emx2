import type { ISheetColumn } from "./sheetColumns";
import { splitRefs } from "./sheetRefs";

export interface IParsedCell {
  value: unknown;
  error?: string;
}

const TRUE_TEXTS = ["true", "yes", "ja", "1", "y"];
const FALSE_TEXTS = ["false", "no", "nee", "0", "n"];
const DAY_FIRST_DATE = /^(\d{1,2})[-/.](\d{1,2})[-/.](\d{4})$/;
const ISO_DATE = /^\d{4}-\d{2}-\d{2}$/;

/** Turns the text of a cell into the value that the JSON rows API expects. */
export function parseCell(column: ISheetColumn, text: string): IParsedCell {
  const trimmed = (text ?? "").trim();
  if (trimmed === "") return { value: null };
  switch (column.kind) {
    case "number": {
      const number = Number(trimmed.replace(",", "."));
      return Number.isNaN(number)
        ? { value: trimmed, error: `'${trimmed}' is not a number` }
        : { value: number };
    }
    case "bool": {
      const lower = trimmed.toLowerCase();
      if (TRUE_TEXTS.includes(lower)) return { value: true };
      if (FALSE_TEXTS.includes(lower)) return { value: false };
      return { value: trimmed, error: `'${trimmed}' is not yes or no` };
    }
    case "date": {
      if (ISO_DATE.test(trimmed)) return { value: trimmed };
      const match = DAY_FIRST_DATE.exec(trimmed);
      if (match) {
        const [, day, month, year] = match;
        return {
          value: `${year}-${month!.padStart(2, "0")}-${day!.padStart(2, "0")}`,
        };
      }
      return {
        value: trimmed,
        error: `'${trimmed}' is not a date (use 2026-12-31 or 31-12-2026)`,
      };
    }
    case "enum": {
      const allowed = column.column.allowedValues ?? [];
      const found = allowed.find(
        (value) => value.toLowerCase() === trimmed.toLowerCase()
      );
      return found
        ? { value: found }
        : {
            value: trimmed,
            error: `'${trimmed}' is not one of: ${allowed.join(", ")}`,
          };
    }
    case "ref":
      return { value: { [column.refKeyId!]: trimmed } };
    case "refs":
      return {
        value: splitRefs(trimmed).map((key) => ({ [column.refKeyId!]: key })),
      };
    default:
      return { value: trimmed };
  }
}
