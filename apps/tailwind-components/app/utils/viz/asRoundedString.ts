export function asRoundedString(value: number | string): string {
  const rounder = new Intl.NumberFormat("en-GB", { maximumFractionDigits: 1 });
  return rounder.format(parseFloat(value as string));
}
