import {NO_ERRORS_SCHEMA} from '@angular/core';
import {ComponentFixture, TestBed} from '@angular/core/testing';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';

import {getTranslocoModule} from '../../../../core/testing/transloco-testing';
import {Book} from '../../../book/model/book.model';
import {ReadStatus} from '../../../book/model/book.model';
import {BookNavigationService} from '../../../book/service/book-navigation.service';
import {UrlHelperService} from '../../../../shared/service/url-helper.service';
import {SeriesSummary} from '../../model/series.model';
import {SeriesCardComponent} from './series-card.component';

function makeBook(id: number, bookType: Book['primaryFile'] extends infer T ? T extends {bookType?: infer U} ? U : never : never = 'EPUB'): Book {
  return {
    id,
    libraryId: 1,
    libraryName: 'Library',
    primaryFile: {
      id,
      bookId: id,
      bookType,
    },
    metadata: {
      bookId: id,
      title: `Book ${id}`,
      coverUpdatedOn: '2026-03-01',
      audiobookCoverUpdatedOn: '2026-03-02',
    },
  };
}

function makeSeries(overrides: Partial<SeriesSummary> = {}): SeriesSummary {
  return {
    seriesName: 'Dune',
    books: [],
    authors: ['Frank Herbert', 'Brian Herbert', 'Kevin J. Anderson'],
    categories: ['Sci-Fi'],
    bookCount: 4,
    readCount: 2,
    progress: 0.48,
    seriesStatus: ReadStatus.READING,
    nextUnread: makeBook(11),
    lastReadTime: null,
    coverBooks: [makeBook(1), makeBook(2, 'AUDIOBOOK')],
    addedOn: null,
    ...overrides,
  };
}

describe('SeriesCardComponent', () => {
  let fixture: ComponentFixture<SeriesCardComponent>;
  let component: SeriesCardComponent;
  let bookNavigation: {readBook: ReturnType<typeof vi.fn>};
  let urlHelper: {
    getThumbnailUrl: ReturnType<typeof vi.fn>;
    getAudiobookThumbnailUrl: ReturnType<typeof vi.fn>;
  };

  beforeEach(async () => {
    bookNavigation = {
      readBook: vi.fn(),
    };
    urlHelper = {
      getThumbnailUrl: vi.fn((bookId: number, updatedOn?: string) => `thumb:${bookId}:${updatedOn ?? 'none'}`),
      getAudiobookThumbnailUrl: vi.fn((bookId: number, updatedOn?: string) => `audio:${bookId}:${updatedOn ?? 'none'}`),
    };

    await TestBed.configureTestingModule({
      imports: [SeriesCardComponent, getTranslocoModule()],
      providers: [
        {provide: BookNavigationService, useValue: bookNavigation},
        {provide: UrlHelperService, useValue: urlHelper},
      ],
      schemas: [NO_ERRORS_SCHEMA],
    }).compileComponents();

    fixture = TestBed.createComponent(SeriesCardComponent);
    component = fixture.componentInstance;
    component.series = makeSeries();
    fixture.detectChanges();
  });

  afterEach(() => {
    TestBed.resetTestingModule();
    vi.restoreAllMocks();
  });

  it('derives progress and author summaries for compact display', () => {
    expect(component.progressPercent).toBe(48);
    expect(component.authorsDisplay).toBe('Frank Herbert, Brian Herbert +1');
  });

  it('builds thumbnail URLs from ebook and audiobook covers', () => {
    expect(component.getCoverUrl(0)).toBe('thumb:1:2026-03-01');
    expect(component.getCoverUrl(1)).toBe('audio:2:2026-03-02');
    expect(component.getCoverUrl(99)).toBeNull();
  });

  it('emits a card click and stops propagation', () => {
    const emitSpy = vi.spyOn(component.cardClick, 'emit');
    const event = {stopPropagation: vi.fn()} as unknown as Event;

    component.onCardClick(event);

    expect(event.stopPropagation).toHaveBeenCalled();
    expect(emitSpy).toHaveBeenCalledWith(component.series);
  });

  it('reads the next unread book when present', () => {
    const event = {stopPropagation: vi.fn()} as unknown as MouseEvent;

    component.readNext(event);

    expect(event.stopPropagation).toHaveBeenCalled();
    expect(bookNavigation.readBook).toHaveBeenCalledWith(component.series.nextUnread);
  });

  it('renders the series name and progress label', () => {
    const text = fixture.nativeElement.textContent as string;
    expect(text).toContain('Dune');
  });

  // TSUNDOKU hl-67n.37: owned of the whole series, read inside it
  function numbered(n: number, read: boolean, type: 'EPUB' | 'AUDIOBOOK' = 'EPUB'): Book {
    const b = makeBook(100 + n * 2 + (type === 'AUDIOBOOK' ? 1 : 0), type);
    return {...b, readStatus: read ? ReadStatus.READ : ReadStatus.UNREAD, metadata: {...b.metadata!, seriesNumber: n}};
  }

  it('shows owned of the series size, counting an ebook and audiobook of one book once', () => {
    fixture.componentRef.setInput('series', makeSeries({books: [numbered(1, true), numbered(1, true, 'AUDIOBOOK'), numbered(2, false), numbered(3, true)]}));
    fixture.componentRef.setInput('seriesSize', 8);
    fixture.detectChanges();

    expect(component.owned).toEqual({owned: 3, read: 2, total: 8});
    expect(fixture.nativeElement.textContent).toContain('3/8');
    expect(fixture.nativeElement.querySelector('.owned-bar .owned').style.width).toBe('38%');
    expect(fixture.nativeElement.querySelector('.owned-bar .read').style.width).toBe('25%');
  });

  it('says complete when every book is owned, and shows no bar when the size is unknown', () => {
    fixture.componentRef.setInput('series', makeSeries({books: [numbered(1, false), numbered(2, false)]}));
    fixture.componentRef.setInput('seriesSize', 2);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.progress-label').textContent).toMatch(/complete/i);

    fixture.componentRef.setInput('seriesSize', null);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.owned-bar')).toBeNull();
    expect(component.owned.total).toBeNull();
  });
});
