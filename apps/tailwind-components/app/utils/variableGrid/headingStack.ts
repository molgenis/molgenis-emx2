import { ROW_HEIGHT } from "./gridWindow";
import type { TableRow } from "./tableRows";

export function headingStack(rows: TableRow[], scrollTop: number): string[] {
  const top = Math.floor(scrollTop / ROW_HEIGHT);
  const stack: { topic: string; index: number }[] = [];
  for (let depth = 0; ; depth++) {
    let found: { topic: string; index: number } | undefined;
    for (let i = Math.min(top + depth, rows.length - 1); i >= 0; i--) {
      const row = rows[i]!;
      if (row.kind === "topic" && row.depth === depth) {
        found = { topic: row.topic, index: i };
        break;
      }
    }
    if (!found || (stack.length > 0 && found.index < stack.at(-1)!.index))
      break;
    stack.push(found);
  }
  return stack.map((s) => s.topic);
}
