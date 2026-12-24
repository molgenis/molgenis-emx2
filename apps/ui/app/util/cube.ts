import type { ICubePanel } from "../../../tailwind-components/types/cube";
import { parsePanels } from "../../../tailwind-components/app/utils/cube/panel";

export function encodePanels(panels: ICubePanel[]): string | undefined {
  return panels.length === 0 ? undefined : JSON.stringify(panels);
}

export function decodePanels(raw: unknown): ICubePanel[] {
  if (typeof raw !== "string") return [];
  try {
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsePanels(parsed) : [];
  } catch (error) {
    console.error("The panels in the URL are not valid JSON", error);
    return [];
  }
}
