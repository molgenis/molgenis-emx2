import { $fetch } from "ofetch";
import type { ISetting } from "../../../metadata-utils/src";
import type { SettingsRow } from "../interfaces/interfaces";

const API_GRAPHQL = "/api/graphql";

export async function getSettings(): Promise<SettingsRow[]> {
  const response = await $fetch<{ data: { _settings: ISetting[] } }>(
    API_GRAPHQL,
    {
      method: "POST",
      body: { query: "{_settings{key,value}}" },
    }
  );
  return response.data._settings.map(toSettingsRow);
}

export async function saveSetting(setting: ISetting) {
  await $fetch(API_GRAPHQL, {
    method: "POST",
    body: {
      query: `mutation change($settings:[MolgenisSettingsInput]){change(settings:$settings){message}}`,
      variables: { settings: [{ key: setting.key, value: setting.value }] },
    },
  });
}

export async function deleteSettings(keys: string[]) {
  await $fetch(API_GRAPHQL, {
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
