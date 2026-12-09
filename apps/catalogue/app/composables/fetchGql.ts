import { moduleToString } from "../../../tailwind-components/app/utils/moduleToString";
import type { DocumentNode } from "graphql";
import type { GqlResp } from "../../interfaces/types";
import { useCatalogueSchema } from "./useCatalogueSchema";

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

  const schema = schemaId ? schemaId : useCatalogueSchema();
  return $fetch(`/${schema}/graphql`, {
    method: "POST",
    body,
  });
}
