import {SeriesRef} from './discovery.models';
import {isOwnedItem, LibraryBookRef, MergedItem} from './series-merge';

/**
 * Tsundoku: an author's books split into the ones you have and the ones you don't (hl-67n.92), so
 * the author page can show your books in their own section at the top. Both halves keep the
 * series grouping and reading order.
 */
export type ShelfHeading = 'series' | 'standalone' | 'collections' | 'more';

export interface Shelf<B extends LibraryBookRef> {
  key: string;
  heading: ShelfHeading;
  series: SeriesRef | null;
  items: MergedItem<B>[];
  /** For a series: how many of its books you have, and how many it has. */
  owned: number;
  total: number;
}

export interface ShelfGroup<B extends LibraryBookRef> {
  series: SeriesRef | null;
  items: MergedItem<B>[];
  owned: number;
  total: number;
}

export interface AuthorShelves<B extends LibraryBookRef> {
  owned: Shelf<B>[];
  missing: Shelf<B>[];
  /** Books you don't have from the folded-away lists. */
  missingRarelyRead: MergedItem<B>[];
  missingCollections: MergedItem<B>[];
}

/**
 * Owned: each series and the standalone books, then owned collections, then everything else you
 * have (rarely-read records the catalogue matched, and library books it doesn't list).
 * Missing: each series and the standalone books; rarely-read records and collections stay apart,
 * folded away as before.
 */
export function splitShelves<B extends LibraryBookRef>(groups: readonly ShelfGroup<B>[], collections: readonly MergedItem<B>[],
                                                       rarelyRead: readonly MergedItem<B>[], rest: readonly MergedItem<B>[]): AuthorShelves<B> {
  const owned: Shelf<B>[] = [];
  const missing: Shelf<B>[] = [];
  const add = (list: Shelf<B>[], shelf: Shelf<B>) => {
    if (shelf.items.length > 0) list.push(shelf);
  };
  for (const g of groups) {
    const id = g.series?.id ?? 'standalone';
    const heading: ShelfHeading = g.series ? 'series' : 'standalone';
    add(owned, {key: `owned-${id}`, heading, series: g.series, items: g.items.filter(isOwnedItem), owned: g.owned, total: g.total});
    add(missing, {key: `missing-${id}`, heading, series: g.series, items: g.items.filter(i => !isOwnedItem(i)), owned: g.owned, total: g.total});
  }
  add(owned, {key: 'owned-collections', heading: 'collections', series: null, items: collections.filter(isOwnedItem), owned: 0, total: 0});
  add(owned, {key: 'owned-more', heading: 'more', series: null, items: [...rarelyRead.filter(isOwnedItem), ...rest], owned: 0, total: 0});
  return {
    owned,
    missing,
    missingRarelyRead: rarelyRead.filter(i => !isOwnedItem(i)),
    missingCollections: collections.filter(i => !isOwnedItem(i)),
  };
}
