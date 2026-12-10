import {Component, computed, input, output} from '@angular/core';
import {RouterLink} from '@angular/router';
import {TranslocoDirective} from '@jsverse/transloco';

import {formatPosition} from './catalog-book-card.component';
import {BookView} from './discovery.models';
import {WantActionsComponent} from './want-actions.component';
import {isAnnounced} from './announced';

/**
 * Tsundoku: a book we don't have, as a grayscale cover card that sits in a grid of library book
 * cards (series and author pages). The cover opens its catalogue page.
 */
@Component({
  selector: 'app-catalog-cover-card',
  imports: [RouterLink, TranslocoDirective, WantActionsComponent],
  template: `
    <ng-container *transloco="let t; prefix: 'tsundoku.discover'">
      <div class="ghost" [class.owned]="!!view().owned">
        <a class="cover" [routerLink]="['/discover/book', view().book.id]" [title]="tooltip()">
          @if (view().book.imageUrl; as src) {
            <img [src]="src" [alt]="view().book.title ?? ''" loading="lazy" referrerpolicy="no-referrer" />
          } @else {
            <div class="placeholder"><i class="pi pi-book"></i><span>{{ view().book.title }}</span></div>
          }
          @if (positionLabel(); as pos) {
            <span class="position">{{ pos }}</span>
          }
          @if (announced()) {
            <span class="not-owned announced">{{ t('upcoming') }}</span>
          } @else if (!view().owned) {
            <span class="not-owned">{{ t('notInLibrary') }}</span>
          }
        </a>
        <a class="title" [routerLink]="['/discover/book', view().book.id]" [title]="tooltip()">{{ view().book.title }}</a>
        <app-want-actions [view]="view()" [compact]="true" (changed)="changed.emit($event)" />
      </div>
    </ng-container>
  `,
  styles: [`
    :host { display: block; }
    .ghost { display: flex; flex-direction: column; gap: 0.3rem; height: 100%; min-width: 0; }
    .cover {
      position: relative; flex: 1 1 auto; min-height: 0; border-radius: 6px; overflow: hidden;
      border: 1px dashed var(--p-content-border-color, var(--surface-border));
      background: var(--p-content-hover-background, var(--surface-hover));
    }
    /* Not in the library: fully grayscale, so it can't be mistaken for a book you have (hl-67n.92). */
    .cover img { width: 100%; height: 100%; object-fit: cover; opacity: 0.7; filter: grayscale(1); transition: opacity 0.15s; }
    .cover:hover img, .cover:focus-visible img { opacity: 1; }
    .ghost.owned .cover img { opacity: 1; filter: none; }
    .placeholder {
      display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 0.5rem;
      height: 100%; padding: 0.5rem; text-align: center; font-size: 0.8rem;
      color: var(--p-text-muted-color, var(--text-color-secondary));
    }
    .placeholder i { font-size: 1.5rem; }
    .position {
      position: absolute; top: 0.3rem; left: 0.3rem; padding: 0.05rem 0.4rem; border-radius: 4px;
      font-size: 0.75rem; font-weight: 600; background: rgb(0 0 0 / 65%); color: #fff;
    }
    .not-owned {
      position: absolute; bottom: 0.3rem; left: 0.3rem; right: 0.3rem; padding: 0.1rem 0.3rem; border-radius: 4px;
      font-size: 0.7rem; text-align: center; background: rgb(0 0 0 / 65%); color: #fff;
    }
    .announced { background: var(--p-primary-color, #3b82f6); color: var(--p-primary-contrast-color, #fff); }
    :host(.fluid) .cover { flex: none; aspect-ratio: 5 / 7; }
    .title {
      font-size: 0.8rem; line-height: 1.2; color: inherit; text-decoration: none;
      overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
    }
    .title:hover { text-decoration: underline; }
  `],
})
export class CatalogCoverCardComponent {
  readonly view = input.required<BookView>();
  readonly position = input<number | null>(null);
  readonly changed = output<BookView>();

  readonly positionLabel = computed(() => {
    const p = this.position();
    return p === null ? null : '#' + formatPosition(p);
  });
  /** Announced, not out yet: says so instead of "not in library" (hl-67n.111). */
  readonly announced = computed(() => isAnnounced(this.view().book));
  readonly tooltip = computed(() => {
    const b = this.view().book;
    return [b.title, b.releaseYear].filter(Boolean).join(' · ');
  });
}
