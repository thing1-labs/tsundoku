import {describe, expect, it} from 'vitest';
import {invalidMetadataFields} from './metadata-field-checks';

describe('invalidMetadataFields (hl-67n.103.6)', () => {
  it('refuses what the tester saved', () => {
    expect(invalidMetadataFields({pageCount: '-5', seriesNumber: '-1', isbn10: 'abc'}))
      .toEqual(['pageCount', 'seriesNumber', 'isbn10']);
  });

  it('accepts real values, including series 0, 1.5 and hyphenated ISBNs', () => {
    expect(invalidMetadataFields({pageCount: 320, seriesNumber: '1.5', seriesTotal: '7', isbn10: '0-306-40615-X', isbn13: '978-0-306-40615-7'})).toEqual([]);
    expect(invalidMetadataFields({seriesNumber: 0})).toEqual([]);
  });

  it('treats empty fields as unknown, not wrong', () => {
    expect(invalidMetadataFields({pageCount: '', seriesNumber: null, isbn13: undefined})).toEqual([]);
  });
});
