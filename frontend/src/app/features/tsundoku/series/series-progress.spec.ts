import {describe, expect, it} from 'vitest';
import {Book, ReadStatus} from '../../book/model/book.model';
import {seriesProgress} from './series-progress';

function book(id: number, n: number | null, read = false, seriesTotal: number | null = null): Book {
  return {id, libraryId: 1, libraryName: 'L', readStatus: read ? ReadStatus.READ : ReadStatus.UNREAD,
    metadata: {bookId: id, title: `B${id}`, seriesNumber: n, seriesTotal}} as Book;
}

describe('seriesProgress (hl-67n.37)', () => {
  it('counts main whole-numbered books once and sizes to the catalogue series', () => {
    const books = [book(1, 1, true), book(2, 1, true), book(3, 2), book(4, 3.5, true), book(5, 4, true)];
    expect(seriesProgress(books, 8)).toEqual({owned: 3, read: 2, total: 8});
  });

  it('falls back to the series total in the metadata, and never shows fewer than owned', () => {
    expect(seriesProgress([book(1, 1), book(2, 2, false, 7)], null)).toEqual({owned: 2, read: 0, total: 7});
    expect(seriesProgress([book(1, 1), book(2, 2), book(3, 3)], 2)).toEqual({owned: 3, read: 0, total: 3});
  });

  it('counts every book when none is numbered, and has no size when nothing says one', () => {
    expect(seriesProgress([book(1, null, true), book(2, null)], null)).toEqual({owned: 2, read: 1, total: null});
  });
});
