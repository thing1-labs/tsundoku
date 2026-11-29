import {describe, expect, it} from 'vitest';

import {defaultQuery, directCatalogId, searchTitle} from './fix-match';

describe('fix match search', () => {
  it('searches on the main title and first author', () => {
    expect(searchTitle('This Inevitable Ruin: Dungeon Crawler Carl Book 7')).toBe('This Inevitable Ruin');
    expect(searchTitle('The Hobbit (Unabridged)')).toBe('The Hobbit');
    expect(searchTitle('Dune - Deluxe Edition')).toBe('Dune');
    expect(defaultQuery('This Inevitable Ruin: DCC 7', ['Matt Dinniman', 'Someone'])).toBe('This Inevitable Ruin Matt Dinniman');
    expect(defaultQuery(null, [])).toBe('');
  });

  it('takes a typed Hardcover book id as a direct pick', () => {
    expect(directCatalogId(' 1464466 ')).toBe('hardcover:1464466');
    expect(directCatalogId('hardcover:42')).toBe('hardcover:42');
    expect(directCatalogId('this-inevitable-ruin')).toBeNull();
    expect(directCatalogId('Dune 2')).toBeNull();
  });
});
