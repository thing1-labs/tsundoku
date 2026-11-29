import {Component, computed, input} from '@angular/core';
import {TranslocoDirective, TranslocoPipe} from '@jsverse/transloco';

import {CatalogCoverCardComponent} from './catalog-cover-card.component';
import {ProviderNoticeComponent} from './provider-notice.component';
import {injectSeriesCatalog} from './series-merge';

/**
 * Tsundoku: the books of a library series that aren't in the library, in reading order, shown below
 * upstream's series grid. Kept in its own component so upstream's series page carries one tag
 * (hl-67n.30): upstream's grid is paged and shows owned books only.
 */
@Component({
  selector: 'app-series-rest-section',
  imports: [TranslocoDirective, TranslocoPipe, CatalogCoverCardComponent, ProviderNoticeComponent],
  template: `
    <ng-container *transloco="let ts; prefix: 'tsundoku.seriesPage'">
      <section class="series-rest" [attr.aria-label]="ts('restOfSeries')">
        <app-provider-notice [problem]="catalog.problem()" [source]="catalog.page()?.source ?? null" />
        @if (catalog.page(); as page) {
          @if (page.entries.length === 0) {
            <p class="note">{{ ts('notOnHardcover') }}</p>
          } @else {
            <div class="toolbar">
              <h3>{{ ts('restOfSeries') }}</h3>
              @if (page.numbered > 0) {
                <span class="count">{{ 'tsundoku.discover.series.youHave' | transloco: {owned: page.ownedNumbered, total: page.numbered} }}</span>
              }
              @if (page.series?.url; as url) {
                <a [href]="url" target="_blank" rel="noopener noreferrer">{{ ts('onHardcover') }} <i class="pi pi-external-link"></i></a>
              }
            </div>
            @if (missing().length === 0) {
              <p class="note">{{ ts('haveAll') }}</p>
            } @else {
              <div class="grid">
                @for (e of missing(); track e.book.book.id) {
                  <app-catalog-cover-card class="fluid" [view]="e.book" [position]="e.position" (changed)="catalog.onChanged($event)" />
                }
              </div>
            }
          }
        } @else if (catalog.loading()) {
          <p class="note"><i class="pi pi-spin pi-spinner"></i> {{ ts('lookingUp') }}</p>
        }
      </section>
    </ng-container>
  `,
  styles: [`
    .series-rest { display: flex; flex-direction: column; gap: 0.75rem; padding: 1.5rem 0 1rem; }
    .toolbar { display: flex; flex-wrap: wrap; align-items: baseline; gap: 0.5rem 1.25rem; }
    .toolbar h3 { margin: 0; font-size: 1.1rem; }
    .count { font-weight: 600; }
    .note { margin: 0; color: var(--color-text-secondary); font-size: 0.875rem; }
    .grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(120px, 1fr)); gap: 16px; }
  `],
})
export class SeriesRestSectionComponent {
  readonly seriesName = input.required<string>();
  protected readonly catalog = injectSeriesCatalog(this.seriesName);
  protected readonly missing = computed(() => (this.catalog.page()?.entries ?? []).filter(e => !e.book.owned));
}
