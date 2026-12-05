import {TestBed} from '@angular/core/testing';
import {provideRouter} from '@angular/router';
import {MessageService} from '@openng/optimus-ui/api';
import {of} from 'rxjs';
import {afterEach, describe, expect, it, vi} from 'vitest';

import {getTranslocoModule} from '../../../core/testing/transloco-testing';
import {PageTitleService} from '../../../shared/service/page-title.service';
import {BookService} from '../../book/service/book.service';
import {TaskHelperService} from '../../settings/task-management/task-helper.service';
import {MatchReview, MatchReviewService, ReviewRow} from './match-review.service';
import {ReviewMatchesPageComponent, ROW_LIMIT} from './review-matches-page.component';

function row(bookId: number, title: string): ReviewRow {
  return {bookId, title, authors: [], hardcoverBookId: null, provider: null, theirTitle: null, reason: null, at: null};
}

describe('ReviewMatchesPageComponent (hl-67n.22)', () => {
  const api = {review: vi.fn(), checkSuspects: vi.fn()};
  const books = {ensureBookDetail: vi.fn()};
  const tasks = {refreshMetadataTask: vi.fn(() => of(void 0))};
  const messages = {add: vi.fn()};

  afterEach(() => {
    vi.clearAllMocks();
    TestBed.resetTestingModule();
  });

  async function render(review: MatchReview): Promise<ReviewMatchesPageComponent> {
    api.review.mockResolvedValue(review);
    TestBed.configureTestingModule({
      imports: [ReviewMatchesPageComponent, getTranslocoModule({translocoConfig: {reRenderOnLangChange: false}})],
      providers: [
        provideRouter([]),
        {provide: MatchReviewService, useValue: api},
        {provide: BookService, useValue: books},
        {provide: TaskHelperService, useValue: tasks},
        {provide: PageTitleService, useValue: {setPageTitle: vi.fn()}},
        {provide: MessageService, useValue: messages},
      ],
    });
    const fixture = TestBed.createComponent(ReviewMatchesPageComponent);
    fixture.detectChanges();
    await fixture.whenStable();
    return fixture.componentInstance;
  }

  const review: MatchReview = {
    suspects: [row(1, 'Guards! Guards!')],
    unmatched: [row(2, 'Sourcery'), row(3, 'Eric')],
    rejected: [],
    suspectsCheckedAt: null,
    hardcoverConfigured: true,
  };

  it('shows the list of the chosen tab, narrowed by the filter', async () => {
    const c = await render(review);
    expect(c.shown().map(r => r.bookId)).toEqual([1]);

    c.tab = 'unmatched';
    expect(c.shown().map(r => r.bookId)).toEqual([2, 3]);

    c.query.set('eric');
    expect(c.shown().map(r => r.bookId)).toEqual([3]);
  });

  it('shows at most ROW_LIMIT rows and counts the rest', async () => {
    const many = Array.from({length: ROW_LIMIT + 5}, (_, i) => row(i + 1, `Book ${i + 1}`));
    const c = await render({...review, unmatched: many});
    c.tab = 'unmatched';
    expect(c.shown().length).toBe(ROW_LIMIT);
    expect(c.hidden()).toBe(5);
  });

  it('runs the suspect check and reloads the lists', async () => {
    const c = await render(review);
    api.checkSuspects.mockResolvedValueOnce({checked: 10, suspects: 0});
    api.review.mockResolvedValueOnce({...review, suspects: []});

    await c.check();

    expect(api.checkSuspects).toHaveBeenCalledOnce();
    expect(c.review()?.suspects).toEqual([]);
    expect(c.checking()).toBe(false);
  });

  it('starts a fetch for one book only once', async () => {
    const c = await render(review);
    c.autoFetch(review.suspects[0]);

    expect(tasks.refreshMetadataTask).toHaveBeenCalledWith(expect.objectContaining({bookIds: [1]}));
    expect(c.fetched().has(1)).toBe(true);
  });

  it('opens Fix Match with the full book', async () => {
    const c = await render(review);
    const book = {id: 2, metadata: {title: 'Sourcery'}};
    books.ensureBookDetail.mockResolvedValueOnce(book);

    await c.fixMatch(review.unmatched[0]);

    expect(books.ensureBookDetail).toHaveBeenCalledWith(2, false);
    expect(c.fixing()).toBe(book);
    expect(c.dialogOpen).toBe(true);
  });
});
