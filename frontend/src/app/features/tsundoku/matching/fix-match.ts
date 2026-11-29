/** "This Inevitable Ruin: Dungeon Crawler Carl Book 7 (Unabridged)" → "This Inevitable Ruin". */
export function searchTitle(title: string | null | undefined): string {
  if (!title) return '';
  const noBrackets = title.replace(/[([{][^)\]}]*[)\]}]/g, ' ');
  return noBrackets.split(/:| - /)[0].replace(/\s+/g, ' ').trim();
}

/** The default search: main title plus the first author. */
export function defaultQuery(title: string | null | undefined, authors: readonly string[] | null | undefined): string {
  return [searchTitle(title), authors?.[0] ?? ''].filter(Boolean).join(' ');
}

/**
 * A Hardcover book typed or pasted straight in: "1464466", "hardcover:1464466".
 * (Slugs and URLs go through search instead.)
 */
export function directCatalogId(input: string): string | null {
  const m = /^\s*(?:hardcover:)?(\d{1,10})\s*$/i.exec(input);
  return m ? `hardcover:${m[1]}` : null;
}
