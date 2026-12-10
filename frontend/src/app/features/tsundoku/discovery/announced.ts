import {CatalogBook} from './discovery.models';

/**
 * Tsundoku: a book the catalogue dates after this year, announced but not out (hl-67n.111).
 * Hardcover lists a series' planned books ("Untitled Stormlight Archive #6", 2031); they are shown
 * marked and left out of every count. Same rule as the backend's `Announced`.
 */
export function isAnnounced(book: Pick<CatalogBook, 'releaseYear'>, thisYear = new Date().getFullYear()): boolean {
  return (book.releaseYear ?? 0) > thisYear;
}
