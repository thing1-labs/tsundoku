import {describe, expect, it} from 'vitest';

import {RequestView, WantFormats} from './discovery.models';
import {missingFormats, satisfies} from './owned-formats';

const ebookOwned = {bookIds: [7], formats: ['EBOOK']};

function request(owned: RequestView['owned'], ...asked: [WantFormats, string][]): RequestView {
  return {owned, requesters: asked.map(([formats, status]) => ({formats, status}))} as unknown as RequestView;
}

describe('satisfies', () => {
  it('needs the format that was asked for', () => {
    expect(satisfies(ebookOwned, 'EBOOK')).toBe(true);
    expect(satisfies(ebookOwned, 'ANY')).toBe(true);
    expect(satisfies(ebookOwned, 'AUDIOBOOK')).toBe(false);
    expect(satisfies(null, 'ANY')).toBe(false);
    expect(satisfies(ebookOwned, 'BOTH')).toBe(false);
    expect(satisfies({bookIds: [7], formats: ['EBOOK', 'AUDIOBOOK']}, 'BOTH')).toBe(true);
  });
});

describe('missingFormats', () => {
  it('leaves out what is owned and what was declined', () => {
    expect(missingFormats(request(ebookOwned, ['AUDIOBOOK', 'WANTED']))).toEqual(['AUDIOBOOK']);
    expect(missingFormats(request(ebookOwned, ['ANY', 'WANTED'], ['AUDIOBOOK', 'QUEUED']))).toEqual(['AUDIOBOOK']);
    expect(missingFormats(request(ebookOwned, ['EBOOK', 'WANTED'], ['AUDIOBOOK', 'DECLINED']))).toEqual([]);
    expect(missingFormats(request(null, ['ANY', 'WANTED']))).toEqual(['ANY']);
    expect(missingFormats(request(ebookOwned, ['BOTH', 'WANTED']))).toEqual(['AUDIOBOOK']);
  });
});
