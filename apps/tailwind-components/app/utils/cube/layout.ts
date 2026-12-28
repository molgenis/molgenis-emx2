import type { ICubeLayout, ICubePanel } from "../../../types/cube";

const DEFAULT_LAYOUT: Record<ICubePanel["kind"], ICubeLayout> = {
  chart: { height: "full", width: 1 },
  pivot: { height: "full", width: 2 },
  count: { height: "quarter", width: 1 },
};

export const defaultLayout = (kind: ICubePanel["kind"]): ICubeLayout => ({
  ...DEFAULT_LAYOUT[kind],
});

export const isLayout = (value: unknown): value is ICubeLayout =>
  typeof value === "object" &&
  value !== null &&
  "height" in value &&
  (value.height === "full" ||
    value.height === "half" ||
    value.height === "quarter") &&
  "width" in value &&
  (value.width === 1 || value.width === 2 || value.width === 3);

export const parseLayout = (
  value: unknown,
  kind: ICubePanel["kind"]
): ICubeLayout =>
  isLayout(value)
    ? { height: value.height, width: value.width }
    : defaultLayout(kind);

export function movePanel<T extends { id: string }>(
  panels: T[],
  id: string,
  toIndex: number
): T[] {
  const moved = panels.find((panel) => panel.id === id);
  if (!moved || toIndex < 0 || toIndex >= panels.length) return panels;
  const rest = panels.filter((panel) => panel.id !== id);
  return [...rest.slice(0, toIndex), moved, ...rest.slice(toIndex)];
}
