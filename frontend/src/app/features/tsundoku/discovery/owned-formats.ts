import {OwnedView, RequestView, WantFormats} from './discovery.models';

/** Whether what the library has answers a request for these formats: an owned ebook does not answer one for the audiobook. */
export function satisfies(owned: OwnedView | null, formats: WantFormats): boolean {
  if (!owned) return false;
  if (formats === 'BOTH') return owned.formats.includes('EBOOK') && owned.formats.includes('AUDIOBOOK');
  return formats === 'ANY' || owned.formats.includes(formats);
}

/** The formats still asked for and not in the library, over the requesters nobody has said no to. */
export function missingFormats(r: RequestView): WantFormats[] {
  const asked = r.requesters.filter(q => q.status !== 'DECLINED')
    .flatMap((q): WantFormats[] => (q.formats === 'BOTH' ? ['EBOOK', 'AUDIOBOOK'] : [q.formats]));
  return [...new Set(asked)].filter(f => !satisfies(r.owned, f));
}
