import {Component, computed, effect, inject, signal, untracked} from '@angular/core';
import {toSignal} from '@angular/core/rxjs-interop';
import {FormsModule} from '@angular/forms';
import {ActivatedRoute, Router, RouterLink} from '@angular/router';
import {map} from 'rxjs';
import {TranslocoDirective, TranslocoService} from '@jsverse/transloco';
import {Button} from '@openng/optimus-ui/button';
import {InputText} from '@openng/optimus-ui/inputtext';
import {ProgressSpinner} from '@openng/optimus-ui/progressspinner';
import {Tag} from '@openng/optimus-ui/tag';

import {PageTitleService} from '../../../shared/service/page-title.service';
import {injectBookActionFeedback} from '../../book/service/book-action-feedback';
import {BookView, DiscoveryProblem, DiscoveryStatus, SearchPage} from './discovery.models';
import {DiscoveryService, discoveryProblem} from './discovery.service';
import {CatalogBookCardComponent} from './catalog-book-card.component';
import {ProviderNoticeComponent} from './provider-notice.component';
import {LatestRequest} from './latest-request';

/** Tsundoku F2: search the catalogue for authors, series and books, owned or not. */
@Component({
  selector: 'app-discover-page',
  imports: [FormsModule, RouterLink, TranslocoDirective, Button, InputText, ProgressSpinner, Tag, CatalogBookCardComponent,
    ProviderNoticeComponent],
  templateUrl: './discover-page.component.html',
  styleUrls: ['./discover-page.component.scss'],
})
export class DiscoverPageComponent {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly discovery = inject(DiscoveryService);
  private readonly pageTitle = inject(PageTitleService);
  private readonly t = inject(TranslocoService);
  private readonly feedback = injectBookActionFeedback();

  readonly query = toSignal(this.route.queryParamMap.pipe(map(p => p.get('q') ?? '')), {initialValue: ''});
  readonly draft = signal('');
  readonly results = signal<SearchPage | null>(null);
  readonly problem = signal<DiscoveryProblem | null>(null);
  readonly loading = signal(false);
  private readonly latest = new LatestRequest();
  readonly status = signal<DiscoveryStatus | null>(null);
  // The page already says "not set up" from the status call; a search answers with the same
  // reason, and showing it twice read as two problems (hl-67n.103.1).
  readonly searchProblem = computed(() => {
    const p = this.problem();
    return p?.reason === 'NOT_CONFIGURED' && this.status()?.configured === false ? null : p;
  });
  readonly hasResults = computed(() => {
    const r = this.results();
    return !!r && (r.authors.length + r.series.length + r.books.length) > 0;
  });

  constructor() {
    this.pageTitle.setPageTitle(this.t.translate('tsundoku.discover.title'));
    void this.discovery.status().then(s => this.status.set(s)).catch(() => undefined);
    effect(() => {
      const q = this.query();
      untracked(() => {
        this.draft.set(q);
        void this.search(q);
      });
    });
  }

  submit(): void {
    const q = this.draft().trim();
    if (q.length < 2) return;
    void this.router.navigate([], {relativeTo: this.route, queryParams: {q}});
  }

  private async search(q: string): Promise<void> {
    // Begun before the early return: clearing the query must also drop a search still in flight.
    const current = this.latest.begin();
    if (q.trim().length < 2) {
      this.results.set(null);
      this.problem.set(null);
      this.loading.set(false);
      return;
    }
    this.loading.set(true);
    this.problem.set(null);
    try {
      const results = await this.discovery.search(q);
      if (!current()) return;
      this.results.set(results);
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

  onChanged(updated: BookView): void {
    const r = this.results();
    if (!r) return;
    this.results.set({...r, books: r.books.map(b => (b.book.id === updated.book.id ? updated : b))});
  }
}
