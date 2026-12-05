import {signal} from '@angular/core';

/*
 * Tsundoku (hl-67n.84, hl-67n.86): a book is finished where its story ends. Project Gutenberg books
 * go on with their licence for several percent after that, so reaching the 99.5% the server counts
 * as finished would mean reading the licence.
 */

const END_MARKERS = [
  /\*\*\*\s*END OF (THE|THIS) PROJECT GUTENBERG E-?BOOK/i,
  /^\s*End of (the )?Project Gutenberg'?s? /i,
];

/** The last page: the server counts 99.5% as finished, a page earlier is close enough here. */
const LAST_PAGE = 0.99;

const markers = new WeakMap<Document, Node | null>();

/** Where a Project Gutenberg book's licence begins in this document, if it does. */
export function gutenbergEnd(doc: Document): Node | null {
  if (markers.has(doc)) {
    return markers.get(doc) ?? null;
  }
  let found: Node | null = doc.getElementById('pg-footer') ?? doc.getElementById('pg-end-separator');
  if (!found) {
    const walker = doc.createTreeWalker(doc.documentElement, NodeFilter.SHOW_TEXT);
    for (let node = walker.nextNode(); node && !found; node = walker.nextNode()) {
      const text = node.textContent ?? '';
      if (END_MARKERS.some(marker => marker.test(text))) {
        found = node;
      }
    }
  }
  markers.set(doc, found);
  return found;
}

/** True when the page on screen reaches the licence, or is the book's last. */
export function storyEnded(range: Range | null | undefined, fraction: number | undefined): boolean {
  if ((fraction ?? 0) >= LAST_PAGE) {
    return true;
  }
  const doc = range?.startContainer.ownerDocument;
  if (!range || !doc) {
    return false;
  }
  const marker = gutenbergEnd(doc);
  return marker !== null && range.comparePoint(marker, 0) <= 0;
}

/** Notices the end once per opening, and only when the reader got there by reading. */
export class StoryEndWatcher {
  readonly shown = signal(false);
  private done = false;
  private readonly onEnd: () => void;

  constructor(onEnd: () => void) {
    this.onEnd = onEnd;
  }

  located(reason: string | null | undefined, range: Range | null | undefined, fraction: number | undefined): void {
    const reading = reason === 'page' || reason === 'snap' || reason === 'scroll';
    if (this.done || !reading || !storyEnded(range, fraction)) {
      return;
    }
    this.done = true;
    this.shown.set(true);
    this.onEnd();
  }

  dismiss(): void {
    this.shown.set(false);
  }
}
