import {TestBed} from '@angular/core/testing';
import {MessageService} from '@openng/optimus-ui/api';
import {afterEach, describe, expect, it, vi} from 'vitest';

import {getTranslocoModule} from '../../../core/testing/transloco-testing';
import {SeriesPage} from './discovery.models';
import {DiscoveryService} from './discovery.service';
import {SeriesCatalogComponent} from './series-catalog.component';

function page(name: string): SeriesPage {
  return {series: {id: 'hardcover:' + name, name, authorName: null, booksCount: null, primaryBooksCount: null, url: null}, entries: [], ownedNumbered: 0, numbered: 0, link: null, source: null};
}

function deferred<T>() {
  let resolve!: (v: T) => void;
  let reject!: (e: unknown) => void;
  const promise = new Promise<T>((res, rej) => { resolve = res; reject = rej; });
  return {promise, resolve, reject};
}

/** hl-67n.24 item 8: a slow answer for the previous series must not replace the current one. */
describe('SeriesCatalogComponent stale answers', () => {
  const discovery = {series: vi.fn(), librarySeries: vi.fn()};

  afterEach(() => {
    vi.clearAllMocks();
    TestBed.resetTestingModule();
  });

  function create(): SeriesCatalogComponent {
    TestBed.configureTestingModule({
      imports: [SeriesCatalogComponent, getTranslocoModule({translocoConfig: {reRenderOnLangChange: false}})],
      providers: [{provide: DiscoveryService, useValue: discovery}, {provide: MessageService, useValue: {add: vi.fn()}}],
    });
    return TestBed.createComponent(SeriesCatalogComponent).componentInstance;
  }

  it('keeps the second series when the first answers last', async () => {
    const first = deferred<SeriesPage>();
    const second = deferred<SeriesPage>();
    discovery.series.mockReturnValueOnce(first.promise).mockReturnValueOnce(second.promise);
    const c = create();

    const a = c.load(null, 'hardcover:1');
    const b = c.load(null, 'hardcover:2');
    second.resolve(page('Cradle'));
    await b;
    first.resolve(page('Traveler'));
    await a;

    expect(c.page()?.series?.name).toBe('Cradle');
    expect(c.loading()).toBe(false);
  });

  it('ignores a late failure of the previous series', async () => {
    const first = deferred<SeriesPage>();
    discovery.series.mockReturnValueOnce(first.promise).mockResolvedValueOnce(page('Cradle'));
    const c = create();

    const a = c.load(null, 'hardcover:1');
    await c.load(null, 'hardcover:2');
    first.reject(new Error('timeout'));
    await a;

    expect(c.page()?.series?.name).toBe('Cradle');
    expect(c.problem()).toBeNull();
  });

  it('keeps showing the spinner while the current request is still out', async () => {
    const first = deferred<SeriesPage>();
    const second = deferred<SeriesPage>();
    discovery.series.mockReturnValueOnce(first.promise).mockReturnValueOnce(second.promise);
    const c = create();

    const a = c.load(null, 'hardcover:1');
    void c.load(null, 'hardcover:2');
    first.resolve(page('Traveler'));
    await a;

    expect(c.loading()).toBe(true);
    expect(c.page()).toBeNull();
  });
});

/** hl-67n.25: picking a language reloads the page with it. */
describe('SeriesCatalogComponent language', () => {
  const discovery = {series: vi.fn(), librarySeries: vi.fn()};

  afterEach(() => {
    vi.clearAllMocks();
    TestBed.resetTestingModule();
  });

  it('asks for the series again in the chosen language', async () => {
    discovery.series.mockResolvedValue(page('Hyperion Cantos'));
    TestBed.configureTestingModule({
      imports: [SeriesCatalogComponent, getTranslocoModule({translocoConfig: {reRenderOnLangChange: false}})],
      providers: [{provide: DiscoveryService, useValue: discovery}, {provide: MessageService, useValue: {add: vi.fn()}}],
    });
    const fixture = TestBed.createComponent(SeriesCatalogComponent);
    fixture.componentRef.setInput('catalogId', 'hardcover:70');
    fixture.detectChanges();
    await fixture.whenStable();

    fixture.componentInstance.onLanguage({language: 'fr', international: true});
    await fixture.whenStable();

    expect(discovery.series).toHaveBeenNthCalledWith(1, 'hardcover:70', undefined);
    expect(discovery.series).toHaveBeenLastCalledWith('hardcover:70', {language: 'fr', international: true});
  });
});

