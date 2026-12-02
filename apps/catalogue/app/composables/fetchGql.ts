import { useSchema } from "#imports";
import { moduleToString } from "../../../tailwind-components/app/utils/moduleToString";
import type { DocumentNode } from "graphql";
import type { GqlResp } from "../../interfaces/types";

export function fetchGql<T>(
  query: string | DocumentNode,
  variables?: object,
  schemaId?: string
): Promise<GqlResp<T>> {
  const queryValue = typeof query !== "string" ? moduleToString(query) : query;
  let body: { query: string; variables?: object } = {
    query: queryValue,
  };

  if (variables) {
    body.variables = variables;
  }

  const schema = schemaId ? schemaId : useSchema();
  return $fetch(`/${schema}/graphql`, {
    method: "POST",
    body,
  });
}
