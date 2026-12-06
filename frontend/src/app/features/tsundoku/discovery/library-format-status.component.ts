import {Component, effect, inject, input, signal, untracked} from '@angular/core';

import {BookView} from './discovery.models';
import {DiscoveryService} from './discovery.service';
import {FormatStatusComponent} from './format-status.component';

/**
 * The format lines on a library book's page (hl-67n.100). The page knows the book's Hardcover id; the catalogue
 * says which formats exist, and the ownership index which ones the library has, across every combined edition.
 * A book with no Hardcover id shows nothing: there is no catalogue entry to ask for.
 */
@Component({
  selector: 'app-library-format-status',
  imports: [FormatStatusComponent],
  template: `
    @if (view(); as view) {
      <app-format-status [view]="view" (changed)="this.view.set($event)" />
    }
  `,
})
export class LibraryFormatStatusComponent {
  private readonly discovery = inject(DiscoveryService);
  readonly hardcoverBookId = input<string | null | undefined>(null);
  readonly view = signal<BookView | null>(null);

  constructor() {
    effect(() => {
      const id = this.hardcoverBookId()?.trim();
      untracked(() => this.view.set(null));
      if (!id) return;
      this.discovery.book(`hardcover:${id}`).then(
        page => {
          if (this.hardcoverBookId()?.trim() === id) this.view.set(page.book);
        },
        // The catalogue may be down or the id stale: the page still works, it only lacks these lines.
        () => undefined,
      );
    });
  }
}
