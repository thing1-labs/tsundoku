import {describe, expect, it} from 'vitest';

import {applyDestination, DestinationTarget, FileDestination} from './import-destinations';

const libraries = [
  {id: 1, paths: [{id: 10, path: '/books/calibre'}, {id: 11, path: '/books/audiobooks'}]},
  {id: 2, paths: [{id: 20, path: '/books/derek'}]},
];
const row = (): DestinationTarget => ({selected: false, selectedLibraryId: null, selectedPathId: null, availablePaths: []});
const dest = (libraryId: number, pathId: number | null): FileDestination => ({fileId: 1, libraryId, pathId, audiobook: true, why: 'MAIN'});

describe('applyDestination', () => {
  it('fills in the library and folder and ticks the row', () => {
    const r = row();
    applyDestination(r, dest(1, 11), libraries);
    expect(r).toEqual({selected: true, selectedLibraryId: '1', selectedPathId: '11',
      availablePaths: [{id: '10', name: '/books/calibre'}, {id: '11', name: '/books/audiobooks'}]});
  });

  it('takes the only folder of a library when the server named none', () => {
    const r = row();
    applyDestination(r, dest(2, null), libraries);
    expect([r.selectedPathId, r.selected]).toEqual(['20', true]);
  });

  it('leaves the folder to a person when it is not known, and does not tick the row', () => {
    const r = row();
    applyDestination(r, dest(1, null), libraries);
    expect([r.selectedLibraryId, r.selectedPathId, r.selected]).toEqual(['1', null, false]);
  });

  it('leaves the row alone without a destination or for a library the page does not know', () => {
    const a = row();
    applyDestination(a, undefined, libraries);
    const b = row();
    applyDestination(b, dest(9, 90), libraries);
    expect([a, b]).toEqual([row(), row()]);
  });
});
