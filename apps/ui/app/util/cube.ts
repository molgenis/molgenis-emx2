import type { LocationQuery, LocationQueryRaw } from "vue-router";
import type {
  CubePageState,
  ICubePanel,
} from "../../../tailwind-components/types/cube";
import { parsePanels } from "../../../tailwind-components/app/utils/cube/panel";

export const cubeTableLink = (
  schema: string,
  tableId: string,
  schemaId?: string
): string => `/${schemaId ?? schema}/${tableId}`;

export function encodeState(
  query: LocationQuery,
  { root, panels }: CubePageState
): LocationQueryRaw {
  return {
    ...query,
    root: root ?? undefined,
    panels: panels.length === 0 ? undefined : JSON.stringify(panels),
  };
}

export function decodeState(query: LocationQuery): CubePageState {
  const root =
    typeof query.root === "string" && query.root !== "" ? query.root : null;
  return { root, panels: root === null ? [] : decodePanels(query.panels) };
}

function decodePanels(raw: unknown): ICubePanel[] {
  if (typeof raw !== "string") return [];
  try {
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsePanels(parsed) : [];
  } catch (error) {
    console.error("The panels in the URL are not valid JSON", error);
    return [];
  }
}
