import {describe, expect, it} from 'vitest';

import {describeSize, folderOf} from './file-details.component';

describe('file details', () => {
  it('describes sizes in the largest sensible unit, with the exact KB', () => {
    expect(describeSize(512)).toBe('512 KB');
    expect(describeSize(2048)).toBe('2.00 MB (2,048 KB)');
    expect(describeSize(1_234_567)).toBe('1.18 GB (1,234,567 KB)');
    expect(describeSize(undefined)).toBeNull();
  });

  it('finds the folder of a path', () => {
    expect(folderOf('/books/calibre/Matt Dinniman/TIR (675)/TIR.epub')).toBe('/books/calibre/Matt Dinniman/TIR (675)');
    expect(folderOf('TIR.epub')).toBeNull();
    expect(folderOf(null)).toBeNull();
  });
});
