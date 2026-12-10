import {describe, expect, it} from 'vitest';

import {Book} from '../../book/model/book.model';
import {BookView, SeriesPage} from './discovery.models';
import {isOwnedItem, MergedItem, mergeSeries, missingNumbers} from './series-merge';

function local(id: number, title: string, seriesNumber?: number): Book {
  // SAFETY: only the fields the merge reads are filled in.
  return {id, libraryId: 1, metadata: {bookId: id, title, seriesName: 'Cradle', seriesNumber}} as Book;
}

function entry(hardcoverId: number, position: number | null, ownedIds: number[] = []): SeriesPage['entries'][number] {
  const view: BookView = {
    book: {
      id: `hardcover:${hardcoverId}`, title: `HC ${hardcoverId}`, subtitle: null, description: null, imageUrl: null,
      releaseYear: null, rating: null, usersCount: null, authors: [], series: [], compilation: false,
      hasEbook: null, hasAudiobook: null, isbns: [], url: null,
    },
    owned: ownedIds.length ? {bookIds: ownedIds, formats: ['EBOOK']} : null,
    want: null,
    openRequests: 0,
  };
  return {position, book: view};
}

function page(entries: SeriesPage['entries']): SeriesPage {
  return {series: null, entries, ownedNumbered: 0, numbered: 0, link: null, source: null};
}

function shape(items: MergedItem[]): string[] {
  return items.map(i => (i.kind === 'library' ? `L${i.book.id}@${i.index}` : `C${i.view.book.id.split(':')[1]}`));
}

describe('mergeSeries', () => {
  const unsouled = local(10, 'Unsouled', 1);
  const blackflame = local(30, 'Blackflame', 3);

  it('shows only the library books when the catalogue has nothing', () => {
    expect(shape(mergeSeries([unsouled, blackflame], null))).toEqual(['L10@0', 'L30@1']);
    expect(shape(mergeSeries([unsouled], page([])))).toEqual(['L10@0']);
  });

  it('puts library copies in place of owned entries and dims the rest, in reading order', () => {
    const merged = mergeSeries([unsouled, blackflame], page([entry(1, 1, [10]), entry(2, 2), entry(3, 3, [30]), entry(4, 4)]));

    expect(shape(merged)).toEqual(['L10@0', 'C2', 'L30@1', 'C4']);
    expect(merged.filter(i => !isOwnedItem(i))).toHaveLength(2);
  });

  it('slots library books the catalogue does not list in by series number, unnumbered last', () => {
    const novella = local(25, 'A side story', 2.5);
    const loose = local(99, 'No number');

    const merged = mergeSeries([unsouled, novella, blackflame, loose], page([entry(1, 1, [10]), entry(2, 2), entry(3, 3, [30])]));

    expect(shape(merged)).toEqual(['L10@0', 'C2', 'L25@1', 'L30@2', 'L99@3']);
  });

  it('shows an owned book once even when two entries match it, and skips repeated entries', () => {
    const merged = mergeSeries([unsouled], page([entry(1, 1, [10]), entry(5, null, [10]), entry(2, 2), entry(2, 2)]));

    expect(shape(merged)).toEqual(['L10@0', 'C2']);
  });

  it('finds owned books outside this series list (different series name) through the lookup', () => {
    const elsewhere = local(77, 'Soulsmith');
    const merged = mergeSeries([unsouled], page([entry(1, 1, [10]), entry(2, 2, [77])]), id => (id === 77 ? elsewhere : undefined));

    expect(shape(merged)).toEqual(['L10@0', 'L77@-1']);
  });

  it('keeps an owned entry as a catalogue card when the library copy is not loaded', () => {
    const merged = mergeSeries([], page([entry(1, 1, [10])]));

    expect(shape(merged)).toEqual(['C1']);
    expect(isOwnedItem(merged[0])).toBe(true);
  });
});

describe('missingNumbers', () => {
  it('lists whole-numbered books we do not have', () => {
    expect(missingNumbers(page([entry(1, 1, [10]), entry(2, 2), entry(3, 2.5), entry(4, 4), entry(5, null)]))).toEqual([2, 4]);
  });

  it('leaves out announced books (hl-67n.111)', () => {
    const announced = entry(6, 6);
    announced.book.book.releaseYear = new Date().getFullYear() + 5;
    expect(missingNumbers(page([entry(1, 1, [10]), entry(2, 2), announced]))).toEqual([2]);
  });
});
