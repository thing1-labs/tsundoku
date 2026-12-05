import {TestBed} from '@angular/core/testing';
import {MessageService} from '@openng/optimus-ui/api';
import {afterEach, describe, expect, it, vi} from 'vitest';

import {getTranslocoModule} from '../../../core/testing/transloco-testing';
import {BookView, SeriesEntry, SeriesPage} from './discovery.models';
import {DiscoveryService} from './discovery.service';
import {SeriesWantAllComponent} from './series-want-all.component';

function entry(position: number | null, overrides: Partial<BookView> = {}): SeriesEntry {
  const id = `hardcover:${position}`;
  return {position, book: {
    book: {id, title: id, subtitle: null, description: null, imageUrl: null, releaseYear: 2020, rating: null, usersCount: null,
      authors: [], series: [], compilation: false, hasEbook: true, hasAudiobook: true, isbns: [], url: null},
    owned: null, want: null, openRequests: 0, ...overrides,
  }};
}

const series: SeriesPage = {
  series: {id: 'hardcover:9', name: 'Cradle', authorName: null, booksCount: null, primaryBooksCount: null, url: null},
  entries: [
    entry(1, {owned: {bookIds: [7], formats: ['EBOOK']}}),
    entry(2, {want: {id: 1, status: 'WANTED', formats: 'ANY', note: null}}),
    entry(2.5),
    entry(3),
    entry(4, {want: {id: 2, status: 'LISTED', formats: 'ANY', note: null}}),
  ],
  ownedNumbered: 1, numbered: 4, link: null, source: null,
};

describe('SeriesWantAllComponent want all', () => {
  const discovery = {wantSeries: vi.fn()};

  afterEach(() => {
    vi.clearAllMocks();
    TestBed.resetTestingModule();
  });

  function create(): SeriesWantAllComponent {
    TestBed.configureTestingModule({
      imports: [SeriesWantAllComponent, getTranslocoModule({translocoConfig: {reRenderOnLangChange: false}})],
      providers: [{provide: DiscoveryService, useValue: discovery}, {provide: MessageService, useValue: {add: vi.fn()}}],
    });
    const fixture = TestBed.createComponent(SeriesWantAllComponent);
    fixture.componentRef.setInput('page', series);
    return fixture.componentInstance;
  }

  it('asks for the main books that are missing and not wanted yet, per format', () => {
    const c = create();
    expect(c.wantable('ANY')).toEqual(['hardcover:3', 'hardcover:4']);
    expect(c.wantable('EBOOK')).toEqual(['hardcover:3', 'hardcover:4']);
    expect(c.wantable('AUDIOBOOK')).toEqual(['hardcover:1', 'hardcover:3', 'hardcover:4']);
    expect(c.wantable('BOTH')).toEqual(['hardcover:1', 'hardcover:3', 'hardcover:4']);
  });

  it('shows the new wants without reloading', async () => {
    discovery.wantSeries.mockResolvedValue([{id: 5, catalogId: 'hardcover:3', status: 'WANTED', formats: 'ANY', note: null}]);
    const c = create();
    const pages: SeriesPage[] = [];
    c.changed.subscribe(p => pages.push(p));

    await c.wantAll('ANY');

    expect(discovery.wantSeries).toHaveBeenCalledWith('hardcover:9', ['hardcover:3', 'hardcover:4'], 'ANY');
    expect(pages[0].entries[3].book.want).toEqual({id: 5, status: 'WANTED', formats: 'ANY', note: null});
    expect(c.wanting()).toBe(false);
  });
});
