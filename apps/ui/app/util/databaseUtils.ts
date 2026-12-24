import { $fetch } from "ofetch";
import type { CreatedDatabase, NewDatabase } from "../interfaces/interfaces";

const API_GRAPHQL = "/api/graphql";
const DATABASE_NAME_REGEX = /^(?!.* _|.*_ )[a-zA-Z][-a-zA-Z0-9 _]{0,30}$/;

export const DATABASE_TEMPLATES = [
  "PET_STORE",
  "MG_CMS",
  "DATA_CATALOGUE",
  "DATA_CATALOGUE_COHORT_STAGING",
  "DATA_CATALOGUE_NETWORK_STAGING",
  "DATA_CATALOGUE_RWE_STAGING",
  "DATA_CATALOGUE_VAC4EU",
  "DATA_CATALOGUE_BIOBANK_STAGING",
  "CATALOGUE_TOOLS_STAGING",
  "UMCG_COHORT_STAGING",
  "UMCU_COHORTS_STAGING",
  "INTEGRATE_COHORTS_STAGING",
  "PATIENT_REGISTRY",
  "PATIENT_REGISTRY_ID_BANK",
  "PATIENT_REGISTRY_STAGING",
  "FAIR_GENOMES",
  "ERN_DASHBOARD",
  "UI_DASHBOARD",
  "BIOBANK_DIRECTORY",
  "BIOBANK_DIRECTORY_STAGING",
  "PROJECTMANAGER",
  "DATA_CATALOGUE_AGGREGATES",
  "TYPE_TEST",
  "PATIENT_REGISTRY_DEMO",
];

export function getDatabaseNameError(
  name: string,
  existingNames: string[]
): string {
  if (!name) {
    return "";
  }
  if (!DATABASE_NAME_REGEX.test(name)) {
    return "Name must start with a letter, followed by letters, numbers, spaces, dashes or underscores. A space immediately before or after an underscore is not allowed. The maximum length is 31 characters.";
  }
  if (existingNames.includes(name)) {
    return `Database '${name}' already exists`;
  }
  return "";
}

export async function createDatabase(
  database: NewDatabase
): Promise<CreatedDatabase> {
  const response = await $fetch<{
    data: { createSchema: { taskId?: string | null } };
  }>(API_GRAPHQL, {
    method: "POST",
    body: {
      query: `mutation createSchema($name:String, $description:String, $template:String, $includeDemoData:Boolean){createSchema(name:$name, description:$description, template:$template, includeDemoData:$includeDemoData){message, taskId}}`,
      variables: database,
    },
  });
  return { name: database.name, taskId: response.data.createSchema.taskId };
}

export async function updateDatabaseDescription(
  name: string,
  description: string
) {
  await $fetch(API_GRAPHQL, {
    method: "POST",
    body: {
      query: `mutation updateSchema($name:String, $description:String){updateSchema(name:$name, description:$description){message}}`,
      variables: { name, description },
    },
  });
}

export async function deleteDatabase(id: string) {
  await $fetch(API_GRAPHQL, {
    method: "POST",
    body: {
      query: `mutation deleteSchema($id:String){deleteSchema(id:$id){message}}`,
      variables: { id },
    },
  });
}
