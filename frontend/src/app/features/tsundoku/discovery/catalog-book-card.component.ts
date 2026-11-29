import {Component, computed, input, output} from '@angular/core';
import {RouterLink} from '@angular/router';
import {TranslocoDirective} from '@jsverse/transloco';

import {BookView} from './discovery.models';
import {WantActionsComponent} from './want-actions.component';

/** One catalogue book as a row: cover, title, series place, year, short description, Want/Get. */
@Component({
  selector: 'app-catalog-book-card',
  imports: [RouterLink, TranslocoDirective, WantActionsComponent],
  templateUrl: './catalog-book-card.component.html',
  styleUrls: ['./catalog-book-card.component.scss'],
})
export class CatalogBookCardComponent {
  readonly view = input.required<BookView>();
  /** Shown before the title, e.g. "3" or "1.5" on a series page. */
  readonly position = input<number | null>(null);
  readonly showSeries = input(true);
  readonly changed = output<BookView>();

  readonly thisYear = new Date().getFullYear();
  readonly upcoming = computed(() => (this.view().book.releaseYear ?? 0) > this.thisYear);
  readonly seriesLabel = computed(() => {
    const s = this.view().book.series.find(x => x.position != null) ?? this.view().book.series.at(0);
    if (!s) return null;
    return s.position != null ? `${s.name} #${formatPosition(s.position)}` : s.name;
  });
  readonly authors = computed(() => this.view().book.authors.map(a => a.name).join(', '));
  readonly positionLabel = computed(() => {
    const p = this.position();
    return p == null ? null : formatPosition(p);
  });
}

export function formatPosition(p: number): string {
  return Number.isInteger(p) ? String(p) : String(Math.round(p * 100) / 100);
}
