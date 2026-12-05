import {describe, expect, it} from 'vitest';

import {filterRows, ReviewRow} from './match-review.service';

function row(bookId: number, title: string, authors: string[] = [], theirTitle: string | null = null): ReviewRow {
  return {bookId, title, authors, hardcoverBookId: null, provider: null, theirTitle, reason: null, at: null};
}

describe('filterRows (hl-67n.22)', () => {
  const rows = [
    row(1, 'Guards! Guards!', ['Terry Pratchett'], 'Small Gods'),
    row(2, 'Mort', ['Terry Pratchett']),
    row(3, 'Leviathan Wakes', ['James S. A. Corey']),
  ];

  it('keeps everything for an empty filter', () => {
    expect(filterRows(rows, '  ').map(r => r.bookId)).toEqual([1, 2, 3]);
  });

  it('needs every typed word, in title, authors or their title, ignoring case', () => {
    expect(filterRows(rows, 'pratchett MORT').map(r => r.bookId)).toEqual([2]);
    expect(filterRows(rows, 'small gods').map(r => r.bookId)).toEqual([1]);
    expect(filterRows(rows, 'corey').map(r => r.bookId)).toEqual([3]);
    expect(filterRows(rows, 'nothing here')).toEqual([]);
  });
});
