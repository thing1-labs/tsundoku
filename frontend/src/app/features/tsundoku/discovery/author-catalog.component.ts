import {Component, computed, effect, inject, input, output, signal, TemplateRef, untracked} from '@angular/core';
import {NgTemplateOutlet} from '@angular/common';
import {RouterLink} from '@angular/router';
import {FormsModule} from '@angular/forms';
import {TranslocoDirective} from '@jsverse/transloco';
import {Button} from '@openng/optimus-ui/button';
import {Checkbox} from '@openng/optimus-ui/checkbox';
import {ProgressSpinner} from '@openng/optimus-ui/progressspinner';

import {UserService} from '../../settings/user-management/user.service';
import {injectBookActionFeedback} from '../../book/service/book-action-feedback';
import {AuthorPage, BookView, CatalogAuthor, DiscoveryProblem, LanguageParams} from './discovery.models';
import {DiscoveryService, discoveryProblem} from './discovery.service';
import {CatalogBookCardComponent} from './catalog-book-card.component';
import {ProviderNoticeComponent} from './provider-notice.component';
import {CatalogCoverCardComponent} from './catalog-cover-card.component';
import {isOwnedItem, LibraryBookRef, MergedItem, placeOwned} from './series-merge';
import {LatestRequest} from './latest-request';
import {LanguageChoice, LanguageChoiceComponent} from './language-choice.component';

/**
 * Every book by an author, owned or not, grouped by series (Tsundoku F2). Give it a library
 * author id (the author page) or a catalogue author id (the discover author page).
 *
 * With `merge` (the author page), books we own show as the page's own library cards, through the
 * `libraryCard` template, and the rest as dimmed cover cards; library books the catalogue doesn't
 * list come last. `available` says whether there's a catalogue answer to show; without one the
 * author page keeps its plain library grid.
 */
@Component({
  selector: 'app-author-catalog',
  imports: [RouterLink, FormsModule, NgTemplateOutlet, TranslocoDirective, Button, Checkbox, ProgressSpinner,
    CatalogBookCardComponent, CatalogCoverCardComponent, ProviderNoticeComponent, LanguageChoiceComponent],
  templateUrl: './author-catalog.component.html',
  styleUrls: ['./author-catalog.component.scss'],
})
export class AuthorCatalogComponent {
  private readonly discovery = inject(DiscoveryService);
  private readonly userService = inject(UserService);
  readonly localAuthorId = input<number | null>(null);
  readonly catalogId = input<string | null>(null);
  /** Show the author's photo, name and bio (the discover page; the library page has its own header). */
  readonly showHeader = input(false);
  readonly merge = input(false);
  /** The author's library books (all of them; see `libraryLoading`). */
  readonly libraryBooks = input<readonly LibraryBookRef[]>([]);
  readonly libraryLoading = input(false);
  readonly libraryCard = input<TemplateRef<{$implicit: LibraryBookRef}> | null>(null);
  readonly available = output<boolean>();

  private readonly feedback = injectBookActionFeedback();

  readonly page = signal<AuthorPage | null>(null);
  readonly problem = signal<DiscoveryProblem | null>(null);
  readonly loading = signal(false);
  private readonly latest = new LatestRequest();
  readonly hideOwned = signal(false);
  readonly showCollections = signal(false);
  readonly showRarelyRead = signal(false);
  readonly candidates = signal<CatalogAuthor[] | null>(null);
  /** The language picked on this page; until then the user's saved choice applies (hl-67n.25). */
  private readonly lang = signal<LanguageParams | undefined>(undefined);

  readonly canManage = computed(() => {
    const p = this.userService.currentUser()?.permissions;
    return !!p && (p.admin || p.canManageLibrary);
  });

  readonly groups = computed(() => {
    const page = this.page();
    if (!page) return [];
    const hide = this.hideOwned();
    return page.groups
      .map(g => ({...g, books: hide ? g.books.filter(b => !b.owned) : g.books, owned: g.books.filter(b => b.owned).length, total: g.books.length}))
      .filter(g => g.books.length > 0);
  });

  /** Merge mode: groups of library cards and dimmed cards, plus the library books left over. */
  readonly merged = computed(() => {
    const page = this.page();
    if (!page || !this.merge()) return null;
    const byId = new Map(this.libraryBooks().map(b => [b.id, b]));
    const used = new Set<number>();
    const lookup = (id: number) => byId.get(id);
    const hide = this.hideOwned();
    const keep = (items: MergedItem<LibraryBookRef>[]) => (hide ? items.filter(i => !isOwnedItem(i)) : items);
    const groups = page.groups.map(g => {
      const items = placeOwned(g.books, v => this.positionIn(v, g.series?.id ?? null), lookup, used);
      return {series: g.series, items: keep(items), owned: g.books.filter(b => b.owned).length, total: g.books.length};
    }).filter(g => g.items.length > 0);
    const collections = keep(placeOwned(page.collections, () => null, lookup, used));
    const rarelyRead = keep(placeOwned(page.rarelyRead, () => null, lookup, used));
    const rest: MergedItem<LibraryBookRef>[] = hide ? [] : this.libraryBooks()
      .filter(b => !used.has(b.id))
      .map(book => ({kind: 'library', book, position: null, index: -1}));
    return {groups, collections, rarelyRead, rest};
  });

  constructor() {
    effect(() => {
      const local = this.localAuthorId();
      const catalog = this.catalogId();
      untracked(() => void this.load(local, catalog));
    });
  }

  async load(local: number | null, catalog: string | null): Promise<void> {
    const current = this.latest.begin();
    const lang = this.lang();
    const request = local != null ? this.discovery.libraryAuthor(local, lang) : catalog ? this.discovery.author(catalog, lang) : null;
    if (!request) return;
    this.loading.set(true);
    this.problem.set(null);
    this.candidates.set(null);
    try {
      const page = await request;
      if (!current()) return;
      this.page.set(page);
      this.emitAvailable();
    } catch (error) {
      if (!current()) return;
      this.available.emit(false);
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
    void this.load(this.localAuthorId(), this.catalogId());
  }

  // Candidates and a chosen link belong to the author they were asked for; drop them if the
  // page has moved on to another author meanwhile.
  async showCandidates(): Promise<void> {
    const local = this.localAuthorId();
    if (local == null) return;
    try {
      const candidates = await this.discovery.authorCandidates(local);
      if (this.localAuthorId() === local) this.candidates.set(candidates);
    } catch (error) {
      if (this.localAuthorId() !== local) return;
      this.problem.set(discoveryProblem(error));
      if (!this.problem()) this.feedback.error('tsundoku.discover.toast.loadFailed', error);
    }
  }

  async choose(author: CatalogAuthor): Promise<void> {
    const local = this.localAuthorId();
    if (local == null) return;
    const current = this.latest.begin();
    this.loading.set(true);
    try {
      const page = await this.discovery.linkAuthor(local, author);
      if (!current()) return;
      this.page.set(page);
      this.candidates.set(null);
      this.emitAvailable();
    } catch (error) {
      if (current()) this.feedback.error('tsundoku.discover.toast.linkFailed', error);
    } finally {
      if (current()) this.loading.set(false);
    }
  }

  trackItem(item: MergedItem<LibraryBookRef>): string {
    return item.kind === 'library' ? `book-${item.book.id}` : `catalog-${item.view.book.id}`;
  }

  private emitAvailable(): void {
    const page = this.page();
    this.available.emit(!!page?.author && (page.groups.length > 0 || page.collections.length > 0));
  }

  positionIn(b: BookView, seriesId: string | null): number | null {
    if (seriesId == null) return null;
    return b.book.series.find(s => s.id === seriesId)?.position ?? null;
  }

  onChanged(updated: BookView): void {
    const page = this.page();
    if (!page) return;
    const swap = (b: BookView) => (b.book.id === updated.book.id ? updated : b);
    this.page.set({
      ...page,
      groups: page.groups.map(g => ({...g, books: g.books.map(swap)})),
      collections: page.collections.map(swap),
      rarelyRead: page.rarelyRead.map(swap),
    });
  }
}
