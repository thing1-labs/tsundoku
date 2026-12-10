import {effect, inject, Signal, signal, untracked} from '@angular/core';

import {Book} from '../../book/model/book.model';
import {injectBookActionFeedback} from '../../book/service/book-action-feedback';
import {BookView, DiscoveryProblem, SeriesPage} from './discovery.models';
import {DiscoveryService, discoveryProblem} from './discovery.service';
import {isAnnounced} from './announced';

/**
 * One slot on a merged series (or author) list: a library book, or a catalogue book shown as a
 * dimmed card. `index` is the library book's place in the page's own book list (for shift-click
 * range selection), or -1 when the book isn't in that list.
 */
export type MergedItem<B extends LibraryBookRef = Book> =
  | {kind: 'library'; book: B; position: number | null; index: number}
  | {kind: 'catalog'; view: BookView; position: number | null};

/** Any library book shape (legacy Book on the series page, BookSummary on the author page). */
export interface LibraryBookRef {
  id: number;
}

/**
 * The whole series in reading order: catalogue entries, with the library's own copies standing in
 * for the ones we own; library books the catalogue doesn't list go in by their series number.
 * Without a catalogue answer it's just the library's books.
 */
export function mergeSeries(local: readonly Book[], page: SeriesPage | null,
                            lookup: (id: number) => Book | undefined = () => undefined): MergedItem[] {
  const indexById = new Map(local.map((b, i) => [b.id, i]));
  const libraryItem = (book: Book, position: number | null): MergedItem =>
    ({kind: 'library', book, position, index: indexById.get(book.id) ?? -1});
  if (!page || page.entries.length === 0) {
    return local.map(b => libraryItem(b, b.metadata?.seriesNumber ?? null));
  }

  const used = new Set<number>();
  const seenCatalog = new Set<string>();
  const items: MergedItem[] = [];
  for (const entry of page.entries) {
    if (seenCatalog.has(entry.book.book.id)) continue; // listed twice by the catalogue
    seenCatalog.add(entry.book.book.id);
    const ids = entry.book.owned?.bookIds ?? [];
    const books = ids.flatMap(id => {
      if (used.has(id)) return [];
      const index = indexById.get(id);
      const book = index !== undefined ? local[index] : lookup(id);
      return book ? [book] : [];
    });
    if (books.length > 0) {
      for (const book of books) {
        used.add(book.id);
        items.push(libraryItem(book, entry.position));
      }
    } else if (ids.length > 0 && ids.every(id => used.has(id))) {
      continue; // already shown at an earlier entry (e.g. an omnibus that is also book 1)
    } else {
      items.push({kind: 'catalog', view: entry.book, position: entry.position});
    }
  }
  for (const book of local) {
    if (!used.has(book.id)) {
      insertByPosition(items, libraryItem(book, book.metadata?.seriesNumber ?? null));
    }
  }
  return items;
}

/**
 * Catalogue books to merged items: the library's copies for the ones we own (each library book
 * once, across calls sharing `used`), catalogue cards for the rest.
 */
export function placeOwned<B extends LibraryBookRef>(views: readonly BookView[], position: (v: BookView) => number | null,
                                                     lookup: (id: number) => B | undefined, used: Set<number>): MergedItem<B>[] {
  return views.flatMap((view): MergedItem<B>[] => {
    const ids = view.owned?.bookIds ?? [];
    const books = ids.filter(id => !used.has(id)).flatMap(id => {
      const book = lookup(id);
      return book ? [book] : [];
    });
    if (books.length > 0) {
      books.forEach(b => used.add(b.id));
      return books.map(book => ({kind: 'library', book, position: position(view), index: -1}));
    }
    if (ids.length > 0 && ids.every(id => used.has(id))) return [];
    return [{kind: 'catalog', view, position: position(view)}];
  });
}

/** Before the first item numbered higher; unnumbered at the end. */
function insertByPosition(items: MergedItem[], item: MergedItem): void {
  const pos = item.position;
  if (pos === null) {
    items.push(item);
    return;
  }
  const at = items.findIndex(i => i.position !== null && i.position > pos);
  if (at === -1) {
    items.push(item);
  } else {
    items.splice(at, 0, item);
  }
}

export function isOwnedItem<B extends LibraryBookRef>(item: MergedItem<B>): boolean {
  return item.kind === 'library' || !!item.view.owned;
}

/** Whole-numbered books the catalogue lists that we don't have, e.g. [2, 5, 7]. */
export function missingNumbers(page: SeriesPage | null): number[] {
  if (!page) return [];
  const have = new Set(page.entries.filter(e => e.book.owned && e.position !== null).map(e => e.position));
  // announced books are not missing yet (hl-67n.111)
  const missing = page.entries.flatMap(e =>
    (e.position !== null && Number.isInteger(e.position) && !have.has(e.position) && !isAnnounced(e.book.book) ? [e.position] : []));
  return [...new Set(missing)];
}

export interface SeriesCatalogState {
  readonly page: Signal<SeriesPage | null>;
  readonly problem: Signal<DiscoveryProblem | null>;
  readonly loading: Signal<boolean>;
  /** A Want/Get changed one catalogue book. */
  onChanged(updated: BookView): void;
  /** The series was linked by hand: show it, unless another series is open by now. */
  linked(name: string, page: SeriesPage): void;
}

/** Loads the catalogue view of a library series whenever its name changes. */
export function injectSeriesCatalog(seriesName: Signal<string>): SeriesCatalogState {
  const discovery = inject(DiscoveryService);
  const feedback = injectBookActionFeedback();
  const page = signal<SeriesPage | null>(null);
  const problem = signal<DiscoveryProblem | null>(null);
  const loading = signal(false);
  let request = 0;

  effect(() => {
    const name = seriesName().trim();
    untracked(() => {
      const mine = ++request;
      page.set(null);
      problem.set(null);
      if (!name) return;
      loading.set(true);
      discovery.librarySeries(name)
        .then(p => {
          if (mine === request) page.set(p);
        })
        .catch((error: unknown) => {
          if (mine !== request) return;
          const p = discoveryProblem(error);
          if (p) {
            problem.set(p);
          } else {
            feedback.error('tsundoku.discover.toast.loadFailed', error);
          }
        })
        .finally(() => {
          if (mine === request) loading.set(false);
        });
    });
  });

  return {
    page,
    problem,
    loading,
    linked(name: string, linkedPage: SeriesPage): void {
      if (name === seriesName()) page.set(linkedPage);
    },
    onChanged(updated: BookView): void {
      const current = page();
      if (!current) return;
      page.set({...current, entries: current.entries.map(e => (e.book.book.id === updated.book.id ? {...e, book: updated} : e))});
    },
  };
}
