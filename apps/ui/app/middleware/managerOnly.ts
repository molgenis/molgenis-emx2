import { defineNuxtRouteMiddleware, navigateTo } from "#app";
import { FetchError } from "ofetch";
import {
  canManageSchema,
  fetchSchemaPermissions,
} from "../../../tailwind-components/app/utils/schemaPermissions";
import { assertString } from "../../../tailwind-components/app/utils/typeUtils";

/**
 * Permissions are fetched instead of taken from `useSchemaPermissions`, because its
 * cached roles can still be those of the previous user right after signing in.
 */
export default defineNuxtRouteMiddleware(async (to) => {
  const schema = to.params.schema;
  assertString(schema, "schema route parameter");

  if (!(await hasManagerAccess(schema))) {
    return navigateTo("/login");
  }
});

/** The backend answers 404 for a schema that the user is not allowed to see. */
async function hasManagerAccess(schema: string): Promise<boolean> {
  try {
    const { admin, roles } = await fetchSchemaPermissions(schema);
    return canManageSchema(admin, roles);
  } catch (error) {
    if (error instanceof FetchError && error.statusCode === 404) return false;
    throw error;
  }
}
