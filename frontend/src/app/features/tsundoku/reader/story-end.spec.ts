import {describe, expect, it, vi} from 'vitest';

import {gutenbergEnd, StoryEndWatcher, storyEnded} from './story-end';

function book(html: string): Document {
  return new DOMParser().parseFromString(`<html><body>${html}</body></html>`, 'text/html');
}

function rangeOver(doc: Document, id: string): Range {
  const range = doc.createRange();
  range.selectNodeContents(doc.getElementById(id) ?? doc.body);
  return range;
}

const gutenberg = '<p id="story">THE END</p><p id="after">*** END OF THE PROJECT GUTENBERG EBOOK ALICE ***</p><p id="licence">Licence</p>';

describe('story end (hl-67n.84)', () => {
  it('finds the end marker of a Project Gutenberg book, old and new style', () => {
    expect(gutenbergEnd(book(gutenberg))?.textContent).toContain('END OF THE PROJECT GUTENBERG');
    expect(gutenbergEnd(book('<p>End of Project Gutenberg\'s Alice, by Lewis Carroll</p>'))).not.toBeNull();
    expect(gutenbergEnd(book('<section id="pg-footer">Licence</section>'))?.nodeName).toBe('SECTION');
    expect(gutenbergEnd(book('<p>*** START OF THE PROJECT GUTENBERG EBOOK ALICE ***</p><p>The end of the story</p>'))).toBeNull();
  });

  it('counts the story as ended when the page reaches the licence, not before', () => {
    const doc = book(gutenberg);
    expect(storyEnded(rangeOver(doc, 'story'), 0.9)).toBe(false);
    expect(storyEnded(rangeOver(doc, 'after'), 0.9)).toBe(true);
    expect(storyEnded(rangeOver(doc, 'licence'), 0.95)).toBe(true);
  });

  it('counts the last page of any book', () => {
    const doc = book('<p id="last">The end.</p>');
    expect(storyEnded(rangeOver(doc, 'last'), 0.5)).toBe(false);
    expect(storyEnded(rangeOver(doc, 'last'), 0.995)).toBe(true);
  });

  it('notices the end once, and only when reached by reading', () => {
    const onEnd = vi.fn();
    const watcher = new StoryEndWatcher(onEnd);
    const doc = book(gutenberg);

    watcher.located('navigation', rangeOver(doc, 'licence'), 0.96);
    watcher.located(null, rangeOver(doc, 'licence'), 0.96);
    expect(onEnd).not.toHaveBeenCalled();

    watcher.located('page', rangeOver(doc, 'after'), 0.96);
    watcher.located('page', rangeOver(doc, 'licence'), 0.97);
    expect(onEnd).toHaveBeenCalledTimes(1);
    expect(watcher.shown()).toBe(true);

    watcher.dismiss();
    expect(watcher.shown()).toBe(false);
  });
});
