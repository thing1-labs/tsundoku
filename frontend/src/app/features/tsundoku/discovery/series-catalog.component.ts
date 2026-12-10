import {Component, computed, effect, inject, input, signal, untracked} from '@angular/core';
import {FormsModule} from '@angular/forms';
import {TranslocoDirective} from '@jsverse/transloco';
import {Checkbox} from '@openng/optimus-ui/checkbox';
import {ProgressSpinner} from '@openng/optimus-ui/progressspinner';

import {injectBookActionFeedback} from '../../book/service/book-action-feedback';
import {BookView, DiscoveryProblem, LanguageParams, SeriesPage} from './discovery.models';
import {DiscoveryService, discoveryProblem} from './discovery.service';
import {CatalogBookCardComponent} from './catalog-book-card.component';
import {ProviderNoticeComponent} from './provider-notice.component';
import {LatestRequest} from './latest-request';
import {SeriesWantAllComponent} from './series-want-all.component';
import {LanguageChoice, LanguageChoiceComponent} from './language-choice.component';
import {isAnnounced} from './announced';

/**
 * Every book in a series, in reading order, with the ones we don't have standing out (Tsundoku F2).
 * Give it a library series name (the series page tab) or a catalogue series id (discover page).
 */
@Component({
  selector: 'app-series-catalog',
  imports: [FormsModule, TranslocoDirective, Checkbox, ProgressSpinner, CatalogBookCardComponent, ProviderNoticeComponent, SeriesWantAllComponent,
    LanguageChoiceComponent],
  template: `
    <ng-container *transloco="let t; prefix: 'tsundoku.discover.series'">
      <div class="series-catalog">
        <app-provider-notice [source]="page()?.source ?? null" [problem]="problem()" />
        @if (loading() && !page()) {
          <div class="loading"><p-progressSpinner strokeWidth="4" /><span>{{ t('loading') }}</span></div>
        }
        @if (page(); as page) {
          @if (!page.series) {
            <p>{{ t('notFound') }}</p>
          } @else {
            @if (showHeader()) {
              <h2 class="title">{{ page.series.name }}</h2>
              @if (page.series.authorName) {
                <div class="by">{{ page.series.authorName }}</div>
              }
            }
            <div class="summary">
              <span class="count">{{ t('youHave', {owned: page.ownedNumbered, total: page.numbered}) }}</span>
              @if (page.ownedNumbered < page.numbered) {
                <span class="missing">{{ t('missing', {numbers: missingNumbers().join(', ')}) }}</span>
              }
              <div class="hide-owned">
                <p-checkbox [binary]="true" [ngModel]="hideMissing()" (ngModelChange)="hideMissing.set($event)" inputId="seriesHideMissing" />
                <label for="seriesHideMissing">{{ t('hideMissing') }}</label>
              </div>
              @if (page.languages) {
                <app-language-choice [languages]="page.languages" id="seriesLanguageInternational" (changed)="onLanguage($event)" />
              }
              @if (page.series.url) {
                <a [href]="page.series.url" target="_blank" rel="noopener noreferrer">{{ t('onHardcover') }} <i class="pi pi-external-link"></i></a>
              }
            </div>
            <app-series-want-all [page]="page" (changed)="onSeries($event)" />
            <div class="books">
              @for (e of entries(); track e.book.book.id) {
                <app-catalog-book-card [view]="e.book" [position]="e.position" [showSeries]="false" (changed)="onChanged($event)" />
              }
            </div>
          }
        }
      </div>
    </ng-container>
  `,
  styles: [`
    .series-catalog { display: flex; flex-direction: column; gap: 1rem; padding: 0.5rem 0; }
    .loading { display: flex; align-items: center; gap: 0.75rem; }
    .title { margin: 0; }
    .by { color: var(--p-text-muted-color, var(--text-color-secondary)); }
    .summary { display: flex; flex-wrap: wrap; align-items: center; gap: 0.5rem 1.25rem; }
    .count { font-weight: 600; }
    .missing { color: var(--p-orange-500, #f97316); }
    .hide-owned { display: inline-flex; align-items: center; gap: 0.4rem; }
    .hide-owned label { cursor: pointer; }
    .books { display: flex; flex-direction: column; gap: 0.5rem; }
  `],
})
export class SeriesCatalogComponent {
  private readonly discovery = inject(DiscoveryService);
  readonly seriesName = input<string | null>(null);
  readonly catalogId = input<string | null>(null);
  readonly showHeader = input(false);

  private readonly feedback = injectBookActionFeedback();

  readonly page = signal<SeriesPage | null>(null);
  readonly problem = signal<DiscoveryProblem | null>(null);
  readonly loading = signal(false);
  private readonly latest = new LatestRequest();
  readonly hideMissing = signal(false);
  /** The language picked on this page; until then the user's saved choice applies (hl-67n.25). */
  private readonly lang = signal<LanguageParams | undefined>(undefined);

  readonly entries = computed(() => {
    const page = this.page();
    if (!page) return [];
    return this.hideMissing() ? page.entries.filter(e => !!e.book.owned) : page.entries;
  });

  /** Whole-numbered books we don't have, e.g. "2, 5, 7". */
  readonly missingNumbers = computed(() => {
    const page = this.page();
    if (!page) return [];
    const have = new Set(page.entries.filter(e => e.book.owned && e.position != null).map(e => e.position));
    // announced books are not missing yet (hl-67n.111)
    const missing = page.entries
      .flatMap(e => (e.position != null && Number.isInteger(e.position) && !have.has(e.position) && !isAnnounced(e.book.book) ? [e.position] : []));
    return [...new Set(missing)];
  });

  constructor() {
    effect(() => {
      const name = this.seriesName();
      const id = this.catalogId();
      untracked(() => void this.load(name, id));
    });
  }

  async load(name: string | null, id: string | null): Promise<void> {
    const current = this.latest.begin();
    const lang = this.lang();
    const request = id ? this.discovery.series(id, lang) : name ? this.discovery.librarySeries(name, lang) : null;
    if (!request) return;
    this.loading.set(true);
    this.problem.set(null);
    try {
      const page = await request;
      if (!current()) return;
      this.page.set(page);
    } catch (error) {
      if (!current()) return;
      const p = discoveryProblem(error);
      if (p) {
        this.problem.set(p);
      } else {
        this.feedback.error('tsundoku.discover.toast.loadFailed', error);
      }
    } finally {
      if (current()) this.loading.set(false);
    }
  }

  onLanguage(choice: LanguageChoice): void {
    this.lang.set(choice);
    void this.load(this.seriesName(), this.catalogId());
  }

  onSeries(updated: SeriesPage): void {
    this.page.set(updated);
  }

  onChanged(updated: BookView): void {
    const page = this.page();
    if (!page) return;
    this.page.set({...page, entries: page.entries.map(e => (e.book.book.id === updated.book.id ? {...e, book: updated} : e))});
  }
}
