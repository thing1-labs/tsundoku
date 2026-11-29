import {Book, ReadStatus} from '../../book/model/book.model';

export interface SeriesProgress {
  /** Main books you have (whole series numbers, each once; every book when none is numbered). */
  owned: number;
  /** Of those, the ones you have read. */
  read: number;
  /** Books in the series, when known; never fewer than you own. */
  total: number | null;
}

/**
 * Tsundoku hl-67n.37: the series card's bar is sized to the whole series ("Own 5 of 8 · Read 3"),
 * not to the books the library happens to have. An ebook and an audiobook of book 2 are one book.
 * The size is the linked catalogue series' count, else the largest "series total" a book's
 * metadata gives.
 */
export function seriesProgress(books: readonly Book[], catalogSize: number | null): SeriesProgress {
  const owned = new Set<number>();
  const read = new Set<number>();
  let unnumbered = 0;
  let unnumberedRead = 0;
  let metadataTotal = 0;
  for (const b of books) {
    const n = b.metadata?.seriesNumber;
    const isRead = b.readStatus === ReadStatus.READ;
    metadataTotal = Math.max(metadataTotal, b.metadata?.seriesTotal ?? 0);
    if (n != null && n >= 1 && Number.isInteger(n)) {
      owned.add(n);
      if (isRead) {
        read.add(n);
      }
    } else if (n == null) {
      unnumbered++;
      if (isRead) {
        unnumberedRead++;
      }
    }
  }
  const ownedCount = owned.size > 0 ? owned.size : unnumbered;
  const readCount = owned.size > 0 ? read.size : unnumberedRead;
  const size = catalogSize && catalogSize > 0 ? catalogSize : metadataTotal > 0 ? metadataTotal : null;
  return {owned: ownedCount, read: readCount, total: size === null ? null : Math.max(size, ownedCount)};
}
