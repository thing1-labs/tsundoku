import {Component, computed, effect, inject, input, signal, untracked} from '@angular/core';
import {Router} from '@angular/router';
import {TranslocoDirective, TranslocoPipe} from '@jsverse/transloco';

import {Button} from '@openng/optimus-ui/button';

import {injectBookActionFeedback} from '../../book/service/book-action-feedback';
import {UserService} from '../../settings/user-management/user.service';
import {CatalogCoverCardComponent} from './catalog-cover-card.component';
import {CatalogSeries} from './discovery.models';
import {DiscoveryService} from './discovery.service';
import {ProviderNoticeComponent} from './provider-notice.component';
import {SeriesWantAllComponent} from './series-want-all.component';
import {injectSeriesCatalog} from './series-merge';

/**
 * Tsundoku: the books of a library series that aren't in the library, in reading order, shown below
 * upstream's series grid. Kept in its own component so upstream's series page carries one tag
 * (hl-67n.30): upstream's grid is paged and shows owned books only.
 */
@Component({
  selector: 'app-series-rest-section',
  imports: [TranslocoDirective, TranslocoPipe, Button, CatalogCoverCardComponent, ProviderNoticeComponent, SeriesWantAllComponent],
  template: `
    <ng-container *transloco="let ts; prefix: 'tsundoku.seriesPage'">
      <section class="series-rest" [attr.aria-label]="ts('restOfSeries')">
        <app-provider-notice [problem]="catalog.problem()" [source]="catalog.page()?.source ?? null" />
        @if (catalog.page(); as page) {
          @if (page.entries.length === 0) {
            @if (candidates().length) {
              <p class="note">{{ ts('didYouMean') }}</p>
              <div class="candidates">
                @for (c of candidates(); track c.id) {
                  <p-button size="small" [outlined]="true" [disabled]="linking()" (onClick)="choose(c)"
                            [label]="ts('candidate', {name: c.name, author: c.authorName ?? '?', count: c.primaryBooksCount ?? c.booksCount ?? 0})" />
                }
              </div>
            } @else {
              <p class="note">{{ ts('notOnHardcover') }}</p>
            }
            @if (canEdit()) {
              <div class="not-series">
                @if (confirming()) {
                  <span class="note">{{ ts('notASeriesConfirm', {name: seriesName()}) }}</span>
                  <p-button size="small" severity="danger" [label]="ts('notASeriesYes')" [disabled]="clearing()" (onClick)="notASeries()" />
                  <p-button size="small" [text]="true" [label]="ts('notASeriesCancel')" [disabled]="clearing()" (onClick)="confirming.set(false)" />
                } @else {
                  <p-button size="small" [text]="true" icon="pi pi-ban" [label]="ts('notASeries')" (onClick)="confirming.set(true)" />
                }
              </div>
            }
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
            <app-series-want-all [page]="page" (changed)="catalog.linked(seriesName(), $event)" />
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
    .candidates { display: flex; flex-wrap: wrap; gap: 0.5rem; }
    .not-series { display: flex; flex-wrap: wrap; align-items: center; gap: 0.5rem; }
    .grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(120px, 1fr)); gap: 16px; }
  `],
})
export class SeriesRestSectionComponent {
  private readonly discovery = inject(DiscoveryService);
  private readonly users = inject(UserService);
  private readonly router = inject(Router);
  private readonly feedback = injectBookActionFeedback();

  readonly seriesName = input.required<string>();
  protected readonly catalog = injectSeriesCatalog(this.seriesName);
  protected readonly missing = computed(() => (this.catalog.page()?.entries ?? []).filter(e => !e.book.owned));
  /** Near matches to pick from, for people who may link a series (hl-67n.60). */
  readonly candidates = signal<CatalogSeries[]>([]);
  readonly linking = signal(false);
  /** "Not a series" asks once before it changes the books (hl-67n.60). */
  readonly confirming = signal(false);
  readonly clearing = signal(false);
  readonly canEdit = computed(() => {
    const p = this.users.currentUser()?.permissions;
    return !!p && (p.admin || p.canEditMetadata);
  });

  constructor() {
    effect(() => {
      const page = this.catalog.page();
      const name = this.seriesName();
      untracked(() => {
        this.candidates.set([]);
        if (page && !page.series && this.canLink()) void this.offer(name);
      });
    });
  }

  private canLink(): boolean {
    const p = this.users.currentUser()?.permissions;
    return !!p && (p.admin || p.canManageLibrary);
  }

  private async offer(name: string): Promise<void> {
    try {
      const found = await this.discovery.seriesCandidates(name);
      if (name === this.seriesName() && !this.catalog.page()?.series) this.candidates.set(found);
    } catch {
      // the page already says the series was not found
    }
  }

  async notASeries(): Promise<void> {
    const name = this.seriesName();
    if (this.clearing()) return;
    this.clearing.set(true);
    try {
      const {cleared} = await this.discovery.notASeries(name);
      this.feedback.show('success', 'tsundoku.seriesPage.toast.notASeries', {count: cleared, name});
      await this.router.navigate(['/series']);
    } catch (error) {
      this.feedback.error('tsundoku.seriesPage.toast.notASeriesFailed', error);
    } finally {
      this.clearing.set(false);
      this.confirming.set(false);
    }
  }

  async choose(series: CatalogSeries): Promise<void> {
    const name = this.seriesName();
    if (this.linking()) return;
    this.linking.set(true);
    try {
      this.catalog.linked(name, await this.discovery.linkSeries(name, series));
    } catch (error) {
      this.feedback.error('tsundoku.seriesPage.toast.linkFailed', error);
    } finally {
      this.linking.set(false);
    }
  }
}
