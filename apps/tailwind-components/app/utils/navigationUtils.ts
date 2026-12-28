import type { nonEmptyColumnValue } from "../../../metadata-utils/src/types";

/**
 * Generates human readable key from keyObject, one way only, only used for readability
 */
export function keySlug(
  keyObject: Record<string, nonEmptyColumnValue> | nonEmptyColumnValue
): string {
  if (typeof keyObject !== "object") {
    return String(keyObject);
  }
  return Object.values(keyObject)
    .map((value) => keySlug(value as nonEmptyColumnValue))
    .join("-");
}
