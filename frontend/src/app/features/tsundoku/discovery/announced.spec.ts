import {describe, expect, it} from 'vitest';

import {isAnnounced} from './announced';

describe('isAnnounced', () => {
  it('is a book dated after this year', () => {
    expect(isAnnounced({releaseYear: 2031}, 2026)).toBe(true);
    expect(isAnnounced({releaseYear: 2027}, 2026)).toBe(true);
  });

  it('is not a book out this year or earlier, or with no year', () => {
    expect(isAnnounced({releaseYear: 2026}, 2026)).toBe(false);
    expect(isAnnounced({releaseYear: 2010}, 2026)).toBe(false);
    expect(isAnnounced({releaseYear: null}, 2026)).toBe(false);
  });
});
