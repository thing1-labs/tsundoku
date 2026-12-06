import {describe, expect, it} from 'vitest';

import {BookView, MyWant} from './discovery.models';
import {formatLines} from './format-status';

const view = (owned: string[], want: Partial<MyWant> | null = null, hasEbook: boolean | null = true,
              hasAudiobook: boolean | null = true): BookView => ({
  book: {id: 'hardcover:1', title: 'Dune', hasEbook, hasAudiobook},
  owned: owned.length ? {bookIds: [1], formats: owned} : null,
  want: want ? {id: 9, status: 'WANTED', formats: 'EBOOK', note: null, ...want} : null,
  openRequests: 0,
} as unknown as BookView);

describe('formatLines', () => {
  it('says which formats the library has and offers the missing one', () => {
    expect(formatLines(view(['EBOOK'])).map(l => [l.format, l.state, l.ask])).toEqual([
      ['EBOOK', 'owned', 'EBOOK'],
      ['AUDIOBOOK', 'open', 'AUDIOBOOK'],
    ]);
  });

  it('shows the request on the formats it covers, and widens it to both for the other one', () => {
    const lines = formatLines(view([], {formats: 'AUDIOBOOK', status: 'QUEUED'}));
    expect(lines[0]).toMatchObject({format: 'EBOOK', state: 'open', ask: 'BOTH'});
    expect(lines[1]).toMatchObject({format: 'AUDIOBOOK', state: 'asked', status: 'QUEUED'});
  });

  it('counts a request for any format against both, and a declined one against none', () => {
    expect(formatLines(view([], {formats: 'ANY'})).map(l => l.state)).toEqual(['asked', 'asked']);
    expect(formatLines(view([], {formats: 'EBOOK', status: 'DECLINED'}))[1]).toMatchObject({state: 'open', ask: 'AUDIOBOOK'});
  });

  it('offers nothing for a format the catalogue says does not exist, but does when it does not know', () => {
    expect(formatLines(view([], null, true, false))[1].state).toBe('none');
    expect(formatLines(view([], null, true, null))[1].state).toBe('open');
  });
});
