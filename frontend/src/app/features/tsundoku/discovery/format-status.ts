import {BookView, WantFormats, WantStatus} from './discovery.models';

/**
 * Tsundoku (hl-67n.100): each format of a book on its own line, so the page says plainly which versions the
 * library has, and each missing one can be asked for by itself.
 */
export type BookFormat = 'EBOOK' | 'AUDIOBOOK';

export interface FormatLine {
  format: BookFormat;
  /** owned: in the library. asked: in your request (see status). open: can be asked for. none: the catalogue has no such edition. */
  state: 'owned' | 'asked' | 'open' | 'none';
  status: WantStatus | null;
  /** What to send to ask for this format: widened to both when your request already covers the other one. */
  ask: WantFormats;
}

const FORMATS: BookFormat[] = ['EBOOK', 'AUDIOBOOK'];

function covers(formats: WantFormats, format: BookFormat): boolean {
  return formats === format || formats === 'BOTH' || formats === 'ANY';
}

export function formatLines(view: BookView): FormatLine[] {
  const owned = view.owned?.formats ?? [];
  const want = view.want;
  return FORMATS.map(format => {
    const exists = format === 'EBOOK' ? view.book.hasEbook : view.book.hasAudiobook;
    const other: BookFormat = format === 'EBOOK' ? 'AUDIOBOOK' : 'EBOOK';
    const ask: WantFormats = want && want.status !== 'DECLINED' && want.formats === other ? 'BOTH' : format;
    if (owned.includes(format)) return {format, state: 'owned', status: null, ask};
    if (want && covers(want.formats, format)) return {format, state: 'asked', status: want.status, ask};
    // false means the catalogue knows it has no such edition; null means it doesn't know, so asking is allowed.
    return {format, state: exists === false ? 'none' : 'open', status: null, ask};
  });
}
