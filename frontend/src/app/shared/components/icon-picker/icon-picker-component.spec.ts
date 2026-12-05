import {describe, expect, it} from 'vitest';

import {iconQuery} from './icon-picker-component';

// NOTE(frontend-seam): Real coverage here needs seams around DOMPurify preview generation,
// batch-upload side effects, dialog closing, and drag/drop DOM events so the SVG-management
// flow can be proven without changing runtime code or reproducing browser-only behavior inline.
describe.skip('IconPickerComponent', () => {
  it('needs a browser-event seam to verify SVG preview, validation, and drag-to-delete flows', () => {
    // TODO(seam): Cover SVG parsing, preview generation, and drag/drop delete behavior once event/DOM seams exist.
  });

  it('needs an upload-result seam to verify partial-success batch messaging and cache refresh behavior', () => {
    // TODO(seam): Cover saveAllSvgs and loadSvgIcons without coupling the spec to live DOMPurify and dialog runtime behavior.
  });
});

// TSUNDOKU (hl-67n.74)
describe('iconQuery', () => {
  it('turns a typed name into the icon name', () => {
    expect(iconQuery('  Book Open ')).toBe('book-open');
    expect(iconQuery('book-open')).toBe('book-open');
  });
});
