import type { Settings } from "../../types/types";

/** The typed settings of a schema; empty when unavailable, so callers fall back to the old keys. */
export async function useSettingsDocument(schema: string): Promise<Settings> {
  try {
    return (
      (await $fetch<Settings>(`/${schema}/api/settings/json`, {
        baseURL: "/",
      })) ?? {}
    );
  } catch (error) {
    console.error(`Error fetching settings of schema ${schema}`, error);
    return {};
  }
}
