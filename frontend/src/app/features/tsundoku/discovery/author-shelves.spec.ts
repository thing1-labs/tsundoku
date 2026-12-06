import {describe, expect, it} from 'vitest';

import {splitShelves} from './author-shelves';
import {BookView, SeriesRef} from './discovery.models';
import {MergedItem} from './series-merge';

interface Ref {
  id: number;
}

const view = (id: string, owned: boolean): BookView => ({book: {id, title: id}, owned: owned ? {bookIds: [1]} : null} as unknown as BookView);
const catalog = (id: string, owned = false): MergedItem<Ref> => ({kind: 'catalog', view: view(id, owned), position: null});
const library = (id: number): MergedItem<Ref> => ({kind: 'library', book: {id}, position: null, index: -1});
const series = (id: string): SeriesRef => ({id, name: id} as unknown as SeriesRef);

describe('splitShelves', () => {
  it('puts the books you have first, each series apart, and the rest below', () => {
    const shelves = splitShelves<Ref>(
      [
        {series: series('dune'), items: [library(1), catalog('dune-2'), library(3)], owned: 2, total: 3},
        {series: null, items: [catalog('alone')], owned: 0, total: 1},
      ],
      [], [], [],
    );

    expect(shelves.owned.map(s => s.key)).toEqual(['owned-dune']);
    expect(shelves.owned[0].items).toEqual([library(1), library(3)]);
    expect(shelves.missing.map(s => s.key)).toEqual(['missing-dune', 'missing-standalone']);
    expect(shelves.missing[0].items).toEqual([catalog('dune-2')]);
  });

  it('counts a catalogue book marked owned as yours even without a library card for it', () => {
    const shelves = splitShelves<Ref>([{series: null, items: [catalog('a', true), catalog('b')], owned: 1, total: 2}], [], [], []);

    expect(shelves.owned[0].items).toEqual([catalog('a', true)]);
    expect(shelves.missing[0].items).toEqual([catalog('b')]);
  });

  it('shows owned collections and leftovers among your books, and keeps the missing ones folded apart', () => {
    const shelves = splitShelves<Ref>([], [library(7), catalog('box')], [library(8), catalog('odd')], [library(9)]);

    expect(shelves.owned.map(s => [s.heading, s.items])).toEqual([
      ['collections', [library(7)]],
      ['more', [library(8), library(9)]],
    ]);
    expect(shelves.missing).toEqual([]);
    expect(shelves.missingCollections).toEqual([catalog('box')]);
    expect(shelves.missingRarelyRead).toEqual([catalog('odd')]);
  });
});
