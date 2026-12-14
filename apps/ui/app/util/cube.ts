import type { ICubePanel } from "../../../tailwind-components/types/cube";

export function encodePanels(panels: ICubePanel[]): string | undefined {
  return panels.length === 0 ? undefined : JSON.stringify(panels);
}

export function decodePanels(raw: unknown): ICubePanel[] {
  if (typeof raw !== "string") return [];
  try {
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed : [];
  } catch (error) {
    console.error("The panels in the URL are not valid JSON", error);
    return [];
  }
}

interface IGraphqlBody {
  data?: unknown;
  errors?: { message?: string }[];
}

export function cubeQuery(schemaId: string) {
  return async (query: string, signal: AbortSignal): Promise<unknown> => {
    const body = await $fetch<IGraphqlBody>(`/${schemaId}/api/graphql`, {
      method: "POST",
      body: { query },
      signal,
    });
    const message = body.errors?.[0]?.message;
    if (message) throw new Error(message);
    return body.data;
  };
}
