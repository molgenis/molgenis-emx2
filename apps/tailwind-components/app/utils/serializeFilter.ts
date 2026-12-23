import type { IGraphQLFilter } from "../../types/filters";

function valueToGql(val: unknown): string {
  if (val === null) return "null";
  if (typeof val === "string") return JSON.stringify(val);
  if (typeof val === "number" || typeof val === "boolean") return String(val);
  if (Array.isArray(val)) {
    return `[${val.map(valueToGql).join(", ")}]`;
  }
  if (typeof val === "object") {
    const obj = val as Record<string, unknown>;
    const entries = Object.entries(obj)
      .map(([k, v]) => `${k}: ${valueToGql(v)}`)
      .join(", ");
    return `{${entries}}`;
  }
  return JSON.stringify(val);
}

export function serializeFilterForQuery(filter: IGraphQLFilter): string {
  if (Object.keys(filter).length === 0) return "";

  return Object.entries(filter)
    .map(([k, v]) => `${k}: ${valueToGql(v)}`)
    .join(", ");
}

export function buildFilterArg(
  filter: IGraphQLFilter,
  otherArgs: Record<string, unknown> = {}
): string {
  const args = Object.entries(otherArgs).map(
    ([name, value]) => `${name}: ${valueToGql(value)}`
  );
  const filterStr = serializeFilterForQuery(filter);
  if (filterStr) args.push(`filter: {${filterStr}}`);
  return args.length > 0 ? `(${args.join(", ")})` : "";
}
