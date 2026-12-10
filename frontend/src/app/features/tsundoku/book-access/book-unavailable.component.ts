import {Component, input} from '@angular/core';
import {RouterLink} from '@angular/router';
import {TranslocoDirective} from '@jsverse/transloco';

import {BookLoadProblem} from './book-unavailable';

/**
 * Tsundoku: shown in place of a book page or the reader when the book can't be loaded. Before, a book
 * from a library you may not see (an old bookmark, a shared link) left the page on "Loading book
 * details..." for good and the reader as a blank screen (hl-67n.106.1.6).
 */
@Component({
  selector: 'app-book-unavailable',
  imports: [RouterLink, TranslocoDirective],
  template: `
    <ng-container *transloco="let t; prefix: 'tsundoku.bookAccess'">
      <div class="unavailable" role="alert">
        <i class="pi" [class.pi-lock]="reason() === 'forbidden'" [class.pi-exclamation-circle]="reason() !== 'forbidden'" aria-hidden="true"></i>
        <h2>{{ t(reason()) }}</h2>
        @if (reason() === 'forbidden') {
          <p>{{ t('forbiddenHint') }}</p>
        }
        <a routerLink="/dashboard">{{ t('back') }}</a>
      </div>
    </ng-container>
  `,
  styles: [`
    :host { display: flex; align-items: center; justify-content: center; min-height: 50vh; padding: 2rem; }
    .unavailable { display: flex; flex-direction: column; align-items: center; gap: 0.75rem; max-width: 28rem; text-align: center; }
    .unavailable i { font-size: 2rem; color: var(--p-text-muted-color, var(--text-color-secondary)); }
    .unavailable h2 { margin: 0; font-size: 1.15rem; }
    .unavailable p { margin: 0; color: var(--p-text-muted-color, var(--text-color-secondary)); }
  `],
})
export class BookUnavailableComponent {
  readonly reason = input.required<BookLoadProblem>();
}
