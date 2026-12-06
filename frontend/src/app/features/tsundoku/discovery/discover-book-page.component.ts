import {Component, computed, effect, inject, signal, untracked} from '@angular/core';
import {toSignal} from '@angular/core/rxjs-interop';
import {ActivatedRoute, RouterLink} from '@angular/router';
import {map} from 'rxjs';
import {TranslocoDirective} from '@jsverse/transloco';
import {ProgressSpinner} from '@openng/optimus-ui/progressspinner';

import {injectBookActionFeedback} from '../../book/service/book-action-feedback';
import {BookPage, BookView, CatalogEdition, DiscoveryProblem} from './discovery.models';
import {DiscoveryService, discoveryProblem} from './discovery.service';
import {formatPosition} from './catalog-book-card.component';
import {ProviderNoticeComponent} from './provider-notice.component';
import {FormatStatusComponent} from './format-status.component';
import {WantActionsComponent} from './want-actions.component';
import {LatestRequest} from './latest-request';

/** /discover/book/:catalogId — one book with every edition (ebook, audiobook, print). */
@Component({
  selector: 'app-discover-book-page',
  imports: [RouterLink, TranslocoDirective, ProgressSpinner, ProviderNoticeComponent, WantActionsComponent, FormatStatusComponent],
  templateUrl: './discover-book-page.component.html',
  styleUrls: ['./discover-book-page.component.scss'],
})
export class DiscoverBookPageComponent {
  private readonly route = inject(ActivatedRoute);
  private readonly discovery = inject(DiscoveryService);
  private readonly feedback = injectBookActionFeedback();

  readonly catalogId = toSignal(this.route.paramMap.pipe(map(p => p.get('catalogId'))), {initialValue: null});
  readonly page = signal<BookPage | null>(null);
  readonly problem = signal<DiscoveryProblem | null>(null);
  readonly loading = signal(false);
  private readonly latest = new LatestRequest();

  readonly editionGroups = computed(() => {
    const editions = this.page()?.editions ?? [];
    const order: CatalogEdition['format'][] = ['EBOOK', 'AUDIOBOOK', 'PRINT', 'UNKNOWN'];
    return order.map(format => ({format, editions: editions.filter(e => e.format === format)})).filter(g => g.editions.length);
  });

  constructor() {
    effect(() => {
      const id = this.catalogId();
      untracked(() => void this.load(id));
    });
  }

  private async load(id: string | null): Promise<void> {
    const current = this.latest.begin();
    if (!id) return;
    this.loading.set(true);
    this.problem.set(null);
    try {
      const page = await this.discovery.book(id);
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

  onChanged(updated: BookView): void {
    const page = this.page();
    if (page) this.page.set({...page, book: updated});
  }

  position(p: number | null): string {
    return p == null ? '' : ` #${formatPosition(p)}`;
  }

  duration(seconds: number | null): string {
    if (!seconds) return '';
    const h = Math.floor(seconds / 3600);
    const m = Math.round((seconds % 3600) / 60);
    return h ? `${h} h ${m} min` : `${m} min`;
  }
}
