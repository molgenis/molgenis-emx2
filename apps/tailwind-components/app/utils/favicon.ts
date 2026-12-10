const faviconUrls = import.meta.glob<string>("../assets/img/*.ico", {
  eager: true,
  query: "?url&no-inline",
  import: "default",
});

const DEFAULT_FAVICON_THEME = "molgenis";

function toFaviconUrl(theme: string): string | undefined {
  return faviconUrls[`../assets/img/${theme}.ico`];
}

export function faviconForTheme(theme: string): string {
  return toFaviconUrl(theme) ?? (toFaviconUrl(DEFAULT_FAVICON_THEME) as string);
}
