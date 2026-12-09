import { useRuntimeConfig } from "#app";

export const fetchSettings = (settingKeys: string[], schemaId?: string) => {
  const body = {
    query: `{_settings (keys: ${JSON.stringify(settingKeys)}){ key, value }}`,
  };

  const schema = schemaId ?? useRuntimeConfig().public.schema;

  return $fetch(`/${schema}/graphql`, {
    method: "POST",
    body,
  });
};
