/** Shortens a count: 13620 becomes 14k, 831 becomes ≈800, and counts up to 100 stay as they are. */
export function formatCount(count: number): string {
  if (count <= 100) {
    return `${count}`;
  }
  const hundreds = Math.round(count / 100) * 100;
  return hundreds < 1000 ? `≈${hundreds}` : `${Math.round(count / 1000)}k`;
}
