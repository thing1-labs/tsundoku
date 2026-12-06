import {describe, expect, it} from 'vitest';

import {afterMerge, bandOf, defaultChoice, DuplicateAuthor, DuplicateGroup, groupKey, mergeRequest} from './author-duplicates';

const author = (id: number, books = 1): DuplicateAuthor => ({id, name: `Author ${id}`, books, hardcoverId: null});
const group = (confidence: number, ...authors: DuplicateAuthor[]): DuplicateGroup => ({confidence, reason: 'SAME_NAME', authors});

describe('author duplicates', () => {
  it('puts spelling-only differences in the sure band, middle names in likely, and the rest in possible', () => {
    expect([100, 95, 90, 85, 80, 70, 50].map(bandOf)).toEqual(['sure', 'sure', 'likely', 'likely', 'likely', 'possible', 'possible']);
  });

  it('keeps the first author and combines the others unless left out', () => {
    const g = group(100, author(5, 7), author(2, 3), author(9, 0));
    const choice = defaultChoice(g);

    expect(mergeRequest(g, choice)).toEqual({keepId: 5, mergeIds: [2, 9]});
    expect(mergeRequest(g, {keepId: 2, excluded: new Set([9])})).toEqual({keepId: 2, mergeIds: [5]});
    expect(mergeRequest(g, {keepId: 2, excluded: new Set([5, 9])})).toBeNull();
  });

  it('removes combined authors everywhere, moves their books to the kept one and drops groups left alone', () => {
    const first = group(100, author(1, 7), author(2, 3));
    const other = group(70, author(2, 3), author(3, 1));
    const third = group(70, author(1, 7), author(4, 2));

    const next = afterMerge([first, other, third], {keepId: 1, mergeIds: [2]});

    expect(next.map(groupKey)).toEqual(['1-4']);
    expect(next[0].authors[0].books).toBe(10);
  });
});
