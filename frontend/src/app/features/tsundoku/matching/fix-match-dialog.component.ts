import {Component, computed, effect, inject, input, model, output, signal, untracked} from '@angular/core';
import {FormsModule} from '@angular/forms';
import {TranslocoDirective, TranslocoService} from '@jsverse/transloco';
import {Button} from '@openng/optimus-ui/button';
import {Dialog} from '@openng/optimus-ui/dialog';
import {InputText} from '@openng/optimus-ui/inputtext';
import {ProgressSpinner} from '@openng/optimus-ui/progressspinner';

import {Book} from '../../book/model/book.model';
import {injectBookActionFeedback} from '../../book/service/book-action-feedback';
import {MetadataRefreshType} from '../../metadata/model/request/metadata-refresh-type.enum';
import {TaskHelperService} from '../../settings/task-management/task-helper.service';
import {formatPosition} from '../discovery/catalog-book-card.component';
import {BookView} from '../discovery/discovery.models';
import {DiscoveryService} from '../discovery/discovery.service';
import {BookMatchService} from './book-match.service';
import {defaultQuery, directCatalogId} from './fix-match';

/**
 * Tsundoku "Fix Match" (like Plex): search Hardcover, pick the right book, and the book is tied to
 * it (Hardcover ids locked; ids from another book cleared, or for an ISBN replaced) and all its metadata replaced from the
 * match: title, cover, series and whatever else the providers have.
 */
@Component({
  selector: 'app-fix-match-dialog',
  imports: [FormsModule, TranslocoDirective, Button, Dialog, InputText, ProgressSpinner],
  template: `
    <ng-container *transloco="let t; prefix: 'tsundoku.fixMatch'">
      <p-dialog [header]="t('title')" [(visible)]="visible" [modal]="true" [closable]="true" [dismissableMask]="true"
                [style]="{ width: '640px' }" [breakpoints]="{ '640px': '95vw' }" appendTo="body">
        <div class="fix-match">
          <p class="current">
            @if (currentId(); as id) {
              {{ t('currentMatch') }}
              @if (book().metadata?.hardcoverId; as slug) {
                <a [href]="'https://hardcover.app/books/' + slug" target="_blank" rel="noopener noreferrer">{{ slug }}</a>
              } @else {
                {{ id }}
              }
              @if (book().metadata?.hardcoverBookIdLocked) { <i class="pi pi-lock" [title]="t('locked')"></i> }
            } @else {
              {{ t('notMatched') }}
            }
          </p>
          <form class="search" (ngSubmit)="search()">
            <label class="sr-only" for="fixMatchQuery">{{ t('searchLabel') }}</label>
            <input pInputText id="fixMatchQuery" name="q" [(ngModel)]="query" [placeholder]="t('placeholder')" autocomplete="off" />
            <p-button type="submit" icon="pi pi-search" [label]="t('search')" [loading]="searching()" />
          </form>
          <p class="hint">{{ t('hint') }}</p>

          @if (direct(); as id) {
            <div class="result direct">
              <div class="info"><span class="name">{{ t('useId', { id: id.split(':')[1] }) }}</span></div>
              <p-button size="small" [label]="t('thisOne')" [loading]="saving() === id" [disabled]="!!saving()" (onClick)="choose(id)" />
            </div>
          }

          @if (searching()) {
            <div class="loading"><p-progressSpinner strokeWidth="4" styleClass="spinner" /></div>
          } @else if (results(); as list) {
            @if (list.length === 0) {
              <p class="empty">{{ t('noResults') }}</p>
            }
            <ul class="results">
              @for (r of list; track r.book.id) {
                <li class="result" [class.current]="r.book.id === currentId()">
                  @if (r.book.imageUrl; as src) {
                    <img [src]="src" alt="" loading="lazy" referrerpolicy="no-referrer" />
                  } @else {
                    <div class="noimg"><i class="pi pi-book"></i></div>
                  }
                  <div class="info">
                    <a class="name" [href]="r.book.url" target="_blank" rel="noopener noreferrer">{{ r.book.title }}</a>
                    @if (r.book.subtitle) { <span class="sub">{{ r.book.subtitle }}</span> }
                    <span class="meta">{{ describe(r) }}</span>
                  </div>
                  @if (r.book.id === currentId()) {
                    <span class="tag">{{ t('current') }}</span>
                  }
                  <p-button size="small" [label]="t('thisOne')" [loading]="saving() === r.book.id" [disabled]="!!saving()" (onClick)="choose(r.book.id)" />
                </li>
              }
            </ul>
          }
        </div>
      </p-dialog>
    </ng-container>
  `,
  styles: [`
    .fix-match { display: flex; flex-direction: column; gap: 0.6rem; }
    .current { margin: 0; color: var(--p-text-muted-color, var(--text-color-secondary)); }
    .search { display: flex; gap: 0.5rem; }
    .search input { flex: 1 1 auto; min-width: 0; }
    .hint, .empty { margin: 0; font-size: 0.8rem; color: var(--p-text-muted-color, var(--text-color-secondary)); }
    .sr-only { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); }
    .loading { display: flex; justify-content: center; padding: 1rem; }
    .results { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: 0.4rem; max-height: 55vh; overflow-y: auto; }
    .result { display: flex; align-items: center; gap: 0.6rem; padding: 0.4rem; border-radius: 6px;
      border: 1px solid var(--p-content-border-color, var(--surface-border)); }
    .result.current { border-color: var(--p-primary-color); }
    .result img, .noimg { width: 42px; height: 60px; flex: none; border-radius: 4px; object-fit: cover; }
    .noimg { display: flex; align-items: center; justify-content: center; background: var(--p-content-hover-background, var(--surface-hover)); }
    .info { display: flex; flex-direction: column; flex: 1 1 auto; min-width: 0; }
    .name { font-weight: 600; color: inherit; }
    .sub, .meta { font-size: 0.8rem; color: var(--p-text-muted-color, var(--text-color-secondary)); overflow: hidden; text-overflow: ellipsis; }
    .tag { font-size: 0.75rem; padding: 0.1rem 0.4rem; border-radius: 4px; background: var(--p-primary-color); color: var(--p-primary-contrast-color, #fff); }
  `],
})
export class FixMatchDialogComponent {
  private readonly discovery = inject(DiscoveryService);
  private readonly matches = inject(BookMatchService);
  private readonly tasks = inject(TaskHelperService);
  private readonly t = inject(TranslocoService);
  private readonly feedback = injectBookActionFeedback();

  readonly book = input.required<Book>();
  readonly visible = model(false);
  readonly matched = output<string>();

  query = '';
  readonly searching = signal(false);
  readonly saving = signal<string | null>(null);
  readonly results = signal<BookView[] | null>(null);
  private readonly typed = signal('');
  readonly direct = computed(() => directCatalogId(this.typed()));
  readonly currentId = computed(() => {
    const id = this.book().metadata?.hardcoverBookId;
    return id ? `hardcover:${id}` : null;
  });

  constructor() {
    // Each time it opens: search for this book straight away.
    effect(() => {
      if (!this.visible()) return;
      untracked(() => {
        const m = this.book().metadata;
        this.query = defaultQuery(m?.title, m?.authors);
        this.results.set(null);
        void this.search();
      });
    });
  }

  async search(): Promise<void> {
    const q = this.query.trim();
    this.typed.set(q);
    if (!q || this.direct()) {
      this.results.set(null);
      return;
    }
    this.searching.set(true);
    try {
      const page = await this.discovery.search(q);
      this.results.set(page.books);
    } catch (error: unknown) {
      this.results.set(null);
      this.feedback.error('tsundoku.fixMatch.toast.searchFailed', error);
    } finally {
      this.searching.set(false);
    }
  }

  async choose(catalogId: string): Promise<void> {
    const book = this.book();
    this.saving.set(catalogId);
    try {
      const result = await this.matches.match(book.id, catalogId);
      // everything the match has a value for replaces what we had: title, cover, series, ...
      this.tasks.refreshMetadataTask({
        refreshType: MetadataRefreshType.BOOKS, bookIds: [book.id], replaceModeOverride: 'REPLACE_WHEN_PROVIDED',
      }).subscribe();
      this.feedback.show('success', 'tsundoku.fixMatch.toast.matched', {title: result.title ?? catalogId});
      this.matched.emit(catalogId);
      this.visible.set(false);
    } catch (error: unknown) {
      this.feedback.error('tsundoku.fixMatch.toast.matchFailed', error);
    } finally {
      this.saving.set(null);
    }
  }

  describe(r: BookView): string {
    const b = r.book;
    const series = b.series.at(0);
    return [
      b.authors.map(a => a.name).join(', '),
      series ? (series.position != null ? `${series.name} #${formatPosition(series.position)}` : series.name) : null,
      b.releaseYear,
      b.usersCount ? this.t.translate('tsundoku.fixMatch.readers', {count: b.usersCount}) : null,
    ].filter(Boolean).join(' · ');
  }
}
