import { type ISchemaMetaData } from "../../../metadata-utils/src/types";
import metadataGql from "../../../tailwind-components/app/gql/metadata";
import { DATA_NOT_FOUND_ERROR } from "../utils/constants";
import { fetchErrorToNuxtError } from "../utils/fetchErrorToNuxtError";
import { moduleToString } from "../utils/moduleToString";

const query = moduleToString(metadataGql);
const cache = new Map<string, Promise<ISchemaMetaData>>();

// Callers that ask at once share one request; a failed request is not kept.
export default (schemaId: string): Promise<ISchemaMetaData> => {
  const cached = cache.get(schemaId);
  if (cached) return cached;
  const pending = request(schemaId).catch((error) => {
    cache.delete(schemaId);
    throw error;
  });
  cache.set(schemaId, pending);
  return pending;
};

async function request(schemaId: string): Promise<ISchemaMetaData> {
  const { data } = await $fetch(`/${schemaId}/graphql`, {
    method: "POST",
    body: {
      query,
    },
  }).catch((error) => {
    console.error(`Could not fetch metadata for schema ${schemaId}, `, error);
    throw fetchErrorToNuxtError(
      error,
      `Could not fetch schema: ${schemaId}. ${DATA_NOT_FOUND_ERROR}`
    );
  });
  return data._schema;
}
