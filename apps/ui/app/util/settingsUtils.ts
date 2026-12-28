import { $fetch } from "ofetch";
import type { ISetting } from "../../../metadata-utils/src";
import type { SettingsRow } from "../interfaces/interfaces";
import { schemaGraphqlUrl } from "./adminUtils";

const API_GRAPHQL = "/api/graphql";

/** Without schemaId the functions below use the system settings. */
export async function getSettings(schemaId?: string): Promise<SettingsRow[]> {
  const settings = schemaId
    ? await fetchSchemaSettings(schemaId)
    : await fetchSystemSettings();
  return settings.map(toSettingsRow);
}

async function fetchSystemSettings(): Promise<ISetting[]> {
  const response = await $fetch<{ data: { _settings: ISetting[] } }>(
    API_GRAPHQL,
    {
      method: "POST",
      body: { query: "{_settings{key,value}}" },
    }
  );
  return response.data._settings;
}

/** Uses `_schema`, because `_settings` of a schema also returns the system wide `isOidcEnabled`. */
async function fetchSchemaSettings(schemaId: string): Promise<ISetting[]> {
  const response = await $fetch<{
    data: { _schema: { settings: ISetting[] } };
  }>(schemaGraphqlUrl(schemaId), {
    method: "POST",
    body: { query: "{_schema{settings{key,value}}}" },
  });
  return response.data._schema.settings;
}

function settingsUrl(schemaId?: string) {
  return schemaId ? schemaGraphqlUrl(schemaId) : API_GRAPHQL;
}

export async function saveSetting(setting: ISetting, schemaId?: string) {
  await $fetch(settingsUrl(schemaId), {
    method: "POST",
    body: {
      query: `mutation change($settings:[MolgenisSettingsInput]){change(settings:$settings){message}}`,
      variables: { settings: [{ key: setting.key, value: setting.value }] },
    },
  });
}

export async function deleteSettings(keys: string[], schemaId?: string) {
  await $fetch(settingsUrl(schemaId), {
    method: "POST",
    body: {
      query: `mutation drop($settings:[DropSettingsInput]){drop(settings:$settings){message}}`,
      variables: { settings: keys.map((key) => ({ key })) },
    },
  });
}

export function toSettingsRow({ key, value }: ISetting): SettingsRow {
  return { key, value: value ?? "", _rowId: { key }, _rowIdString: key };
}

export function filterSettings(
  settings: SettingsRow[],
  search = ""
): SettingsRow[] {
  const term = search.trim().toLowerCase();
  return settings.filter(({ key, value }) =>
    [key, value].some((text) => text.toLowerCase().includes(term))
  );
}

export function getSettingKeyError(
  key: string,
  existingKeys: string[]
): string {
  return existingKeys.includes(key) ? `Setting '${key}' already exists` : "";
}
