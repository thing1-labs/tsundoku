import {Component, computed, input} from '@angular/core';
import {DatePipe} from '@angular/common';
import {TranslocoDirective} from '@jsverse/transloco';
import {Message} from '@openng/optimus-ui/message';

import {DiscoveryProblem, Source} from './discovery.models';

/**
 * Says plainly when the catalogue provider failed ("key rejected", "daily limit used up until …")
 * or when a saved copy is shown instead of fresh data. Also credits Hardcover as the source.
 */
@Component({
  selector: 'app-provider-notice',
  imports: [Message, TranslocoDirective, DatePipe],
  template: `
    <ng-container *transloco="let t; prefix: 'tsundoku.discover.provider'">
      @if (problem(); as p) {
        <div class="provider-message"><p-message severity="warn">
          {{ t('problem.' + p.reason) }}
          @if (p.retryAfter) {
            {{ t('retryAfter', {time: (p.retryAfter | date: 'shortTime')}) }}
          }
        </p-message></div>
      } @else if (staleSource(); as src) {
        <div class="provider-message"><p-message severity="info">
          {{ t('stale', {date: (src.fetchedAt | date: 'medium')}) }}
          @if (src.problem; as reason) {
            {{ t('problem.' + reason) }}
          }
        </p-message></div>
      }
      @if (showCredit()) {
        <!-- TSUNDOKU (hl-67n.60): ComicVine's terms ask for credit on pages built from its data -->
        @if (source()?.provider === 'comicvine') {
          <div class="credit">{{ t('credit') }} <a href="https://comicvine.gamespot.com" target="_blank" rel="noopener noreferrer">ComicVine</a></div>
        } @else {
          <div class="credit">{{ t('credit') }} <a href="https://hardcover.app" target="_blank" rel="noopener noreferrer">Hardcover</a></div>
        }
      }
    </ng-container>
  `,
  styles: [`
    :host { display: block; }
    .credit { font-size: 0.75rem; color: var(--p-text-muted-color, var(--text-color-secondary)); margin-top: 0.25rem; }
    .provider-message { margin-bottom: 0.75rem; }
  `],
})
export class ProviderNoticeComponent {
  readonly source = input<Source | null>(null);
  readonly problem = input<DiscoveryProblem | null>(null);
  readonly showCredit = computed(() => this.source() != null);
  /** The source, when what's shown is an older copy kept because the provider failed. */
  readonly staleSource = computed(() => {
    const s = this.source();
    return s?.stale ? s : null;
  });
}
