import {Component, computed, inject, OnInit, signal} from '@angular/core';
import {DatePipe} from '@angular/common';
import {FormsModule} from '@angular/forms';
import {RouterLink} from '@angular/router';
import {TranslocoDirective, TranslocoService} from '@jsverse/transloco';
import {Button} from '@openng/optimus-ui/button';
import {InputText} from '@openng/optimus-ui/inputtext';
import {ProgressSpinner} from '@openng/optimus-ui/progressspinner';
import {Tab, TabList, TabPanel, TabPanels, Tabs} from '@openng/optimus-ui/tabs';

import {PageTitleService} from '../../../shared/service/page-title.service';
import {injectBookActionFeedback} from '../../book/service/book-action-feedback';
import {BookService} from '../../book/service/book.service';
import {Book} from '../../book/model/book.model';
import {TaskHelperService} from '../../settings/task-management/task-helper.service';
import {MetadataRefreshType} from '../../metadata/model/request/metadata-refresh-type.enum';
import {FixMatchDialogComponent} from './fix-match-dialog.component';
import {filterRows, MatchReview, MatchReviewService, ReviewRow} from './match-review.service';

/** Rows shown per list; the filter narrows the rest. */
export const ROW_LIMIT = 200;

type ListName = 'suspects' | 'unmatched' | 'rejected';

/**
 * Tsundoku (hl-67n.22): Review Matches. Books whose catalogue match looks wrong (Suspect), is
 * missing (Unmatched) or was refused by the last fetch (Rejected), each with Fix Match and Auto Fetch.
 */
@Component({
  selector: 'app-review-matches-page',
  imports: [DatePipe, FormsModule, RouterLink, TranslocoDirective, Button, InputText, ProgressSpinner,
    Tabs, TabList, Tab, TabPanels, TabPanel, FixMatchDialogComponent],
  template: `
    <ng-container *transloco="let t; prefix: 'tsundoku.reviewMatches'">
      <div class="review-page">
        <header class="review-header">
          <h2>{{ t('title') }}</h2>
          <p class="review-intro">{{ t('intro') }}</p>
        </header>

        @if (review(); as r) {
          <p-tabs [(value)]="tab">
            <p-tablist>
              <p-tab value="suspects">{{ t('suspects') }} ({{ r.suspects.length }})</p-tab>
              <p-tab value="unmatched">{{ t('unmatched') }} ({{ r.unmatched.length }})</p-tab>
              <p-tab value="rejected">{{ t('rejected') }} ({{ r.rejected.length }})</p-tab>
            </p-tablist>
            <p-tabpanels>
              <p-tabpanel value="suspects">
                <div class="review-actions">
                  <p-button [label]="t('check')" icon="pi pi-refresh" size="small" [loading]="checking()"
                            [disabled]="!r.hardcoverConfigured" (onClick)="check()" />
                  <span class="review-note">
                    @if (!r.hardcoverConfigured) {
                      {{ t('noHardcover') }}
                    } @else if (r.suspectsCheckedAt) {
                      {{ t('checkedAt', {when: (r.suspectsCheckedAt | date: 'medium')}) }}
                    } @else {
                      {{ t('neverChecked') }}
                    }
                  </span>
                </div>
                <p class="review-help">{{ t('suspectsHelp') }}</p>
              </p-tabpanel>
              <p-tabpanel value="unmatched">
                <p class="review-help">{{ t('unmatchedHelp') }}</p>
              </p-tabpanel>
              <p-tabpanel value="rejected">
                <p class="review-help">{{ t('rejectedHelp') }}</p>
              </p-tabpanel>
            </p-tabpanels>
          </p-tabs>

          <input pInputText class="review-filter" [placeholder]="t('filter')" [ngModel]="query()" (ngModelChange)="query.set($event)" />

          @if (shown().length === 0) {
            <p class="review-empty">{{ t('empty') }}</p>
          } @else {
            <ul class="review-list">
              @for (row of shown(); track row.bookId + (row.provider ?? '')) {
                <li class="review-row">
                  <div class="review-book">
                    <a [routerLink]="['/book', row.bookId]" class="review-title">{{ row.title || ('#' + row.bookId) }}</a>
                    @if (row.authors.length) { <span class="review-authors">{{ row.authors.join(', ') }}</span> }
                    @if (row.theirTitle || row.reason) {
                      <span class="review-why">
                        @if (row.provider) { {{ row.provider }}: }
                        @if (row.theirTitle) { “{{ row.theirTitle }}” · }
                        {{ row.reason }}
                      </span>
                    }
                  </div>
                  <div class="review-buttons">
                    <p-button [label]="t('fixMatch')" size="small" severity="secondary" [loading]="opening() === row.bookId"
                              (onClick)="fixMatch(row)" />
                    <p-button [label]="t('autoFetch')" size="small" severity="secondary" [text]="true"
                              [disabled]="fetched().has(row.bookId)" (onClick)="autoFetch(row)" />
                  </div>
                </li>
              }
            </ul>
            @if (hidden() > 0) {
              <p class="review-note">{{ t('more', {count: hidden()}) }}</p>
            }
          }
        } @else if (failed()) {
          <p class="review-empty">{{ t('loadFailed') }}</p>
        } @else {
          <p-progressSpinner styleClass="review-spinner" />
        }

        @if (fixing(); as book) {
          <app-fix-match-dialog [book]="book" [(visible)]="dialogOpen" (matched)="reload()" />
        }
      </div>
    </ng-container>
  `,
  styles: [`
    :host { overflow-y: auto; }
    .review-page { padding: 1rem; display: flex; flex-direction: column; gap: 0.75rem; max-width: 70rem; }
    .review-header h2 { margin: 0; }
    .review-intro, .review-help, .review-note { color: var(--p-text-muted-color); margin: 0; }
    .review-actions { display: flex; align-items: center; gap: 0.75rem; flex-wrap: wrap; margin-bottom: 0.5rem; }
    .review-filter { width: 100%; max-width: 24rem; }
    .review-list { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; }
    .review-row { display: flex; justify-content: space-between; align-items: center; gap: 1rem; padding: 0.5rem 0;
      border-bottom: 1px solid var(--p-content-border-color); flex-wrap: wrap; }
    .review-book { display: flex; flex-direction: column; min-width: 0; flex: 1 1 18rem; }
    .review-title { font-weight: 600; overflow-wrap: anywhere; }
    .review-authors, .review-why { font-size: 0.875rem; color: var(--p-text-muted-color); overflow-wrap: anywhere; }
    .review-buttons { display: flex; gap: 0.25rem; }
    .review-empty { padding: 2rem 0; color: var(--p-text-muted-color); }
  `],
})
export class ReviewMatchesPageComponent implements OnInit {
  private readonly api = inject(MatchReviewService);
  private readonly books = inject(BookService);
  private readonly tasks = inject(TaskHelperService);
  private readonly t = inject(TranslocoService);
  private readonly pageTitle = inject(PageTitleService);
  private readonly feedback = injectBookActionFeedback();

  readonly review = signal<MatchReview | null>(null);
  readonly failed = signal(false);
  readonly checking = signal(false);
  readonly query = signal('');
  readonly opening = signal<number | null>(null);
  readonly fixing = signal<Book | null>(null);
  readonly fetched = signal<ReadonlySet<number>>(new Set());
  dialogOpen = false;
  private readonly tabValue = signal<ListName>('suspects');

  get tab(): ListName {
    return this.tabValue();
  }

  set tab(value: string | number | undefined) {
    if (value === 'suspects' || value === 'unmatched' || value === 'rejected') {
      this.tabValue.set(value);
    }
  }

  private readonly filtered = computed(() => {
    const r = this.review();
    return r ? filterRows(r[this.tabValue()], this.query()) : [];
  });
  readonly shown = computed(() => this.filtered().slice(0, ROW_LIMIT));
  readonly hidden = computed(() => Math.max(0, this.filtered().length - ROW_LIMIT));

  ngOnInit(): void {
    this.pageTitle.setPageTitle(this.t.translate('tsundoku.reviewMatches.title'));
    void this.reload();
  }

  async reload(): Promise<void> {
    try {
      this.review.set(await this.api.review());
      this.failed.set(false);
    } catch {
      this.failed.set(true);
    }
  }

  async check(): Promise<void> {
    this.checking.set(true);
    try {
      const result = await this.api.checkSuspects();
      this.feedback.show('success', 'tsundoku.reviewMatches.toast.checked', {checked: result.checked, suspects: result.suspects});
      await this.reload();
    } catch (error: unknown) {
      this.feedback.error('tsundoku.reviewMatches.toast.checkFailed', error);
    } finally {
      this.checking.set(false);
    }
  }

  async fixMatch(row: ReviewRow): Promise<void> {
    this.opening.set(row.bookId);
    try {
      this.fixing.set(await this.books.ensureBookDetail(row.bookId, false));
      this.dialogOpen = true;
    } catch (error: unknown) {
      this.feedback.error('tsundoku.reviewMatches.toast.openFailed', error);
    } finally {
      this.opening.set(null);
    }
  }

  autoFetch(row: ReviewRow): void {
    this.tasks.refreshMetadataTask({refreshType: MetadataRefreshType.BOOKS, bookIds: [row.bookId]}).subscribe();
    this.fetched.update(s => new Set([...s, row.bookId]));
    this.feedback.show('success', 'tsundoku.reviewMatches.toast.fetching', {title: row.title ?? String(row.bookId)});
  }
}
