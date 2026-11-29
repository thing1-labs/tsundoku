import {Component, computed, DestroyRef, inject, OnInit, output, signal} from '@angular/core';
import {TranslocoDirective, TranslocoService} from '@jsverse/transloco';
import {ConfirmationService} from '@openng/optimus-ui/api';
import {Button} from '@openng/optimus-ui/button';
import {ProgressBar} from '@openng/optimus-ui/progressbar';
import {Tooltip} from '@openng/optimus-ui/tooltip';

import {injectBookActionFeedback} from '../../book/service/book-action-feedback';
import {AuthorInfoService, AuthorInfoStatus} from './author-info.service';

const POLL_MS = 2000;
/** Failed polls in a row, during a run, before the component gives up and hides itself. */
const MAX_POLL_FAILURES = 5;

/**
 * Tsundoku: "Fetch Missing Info" on the authors page. Starts the server-side run and shows its
 * progress; the run carries on if you leave the page, and its progress shows again when you return.
 */
@Component({
  selector: 'app-author-info-fetch',
  imports: [Button, ProgressBar, Tooltip, TranslocoDirective],
  template: `
    <ng-container *transloco="let t; prefix: 'tsundoku.authors.fetch'">
      @if (status(); as s) {
        @if (s.progress.running) {
          <div class="fetch-progress" role="status">
            <span class="label">
              {{ t('running', {done: s.progress.done, total: s.progress.total, updated: s.progress.updated}) }}
            </span>
            <p-progressbar [value]="percent()" [showValue]="false" />
          </div>
        } @else {
          <p-button size="small" [outlined]="true" icon="pi pi-images" [label]="t('button')"
                    [disabled]="s.missing === 0 || starting()" (onClick)="confirmStart(s)"
                    [pTooltip]="s.missing === 0 ? t('nothingMissing') : t('tooltip', {count: s.missing})"
                    tooltipPosition="bottom" />
        }
      }
    </ng-container>
  `,
  styles: [`
    :host { display: inline-flex; align-items: center; }
    .fetch-progress { display: flex; flex-direction: column; gap: 0.25rem; min-width: 14rem; }
    .label { font-size: 0.8rem; color: var(--p-text-muted-color, var(--text-color-secondary)); }
  `],
})
export class AuthorInfoFetchComponent implements OnInit {
  private readonly service = inject(AuthorInfoService);
  private readonly confirmation = inject(ConfirmationService);
  private readonly t = inject(TranslocoService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly feedback = injectBookActionFeedback();

  /** A run finished while the page was open (reload the authors). */
  readonly finished = output<void>();

  readonly status = signal<AuthorInfoStatus | null>(null);
  readonly starting = signal(false);
  readonly percent = computed(() => {
    const p = this.status()?.progress;
    return p && p.total > 0 ? Math.round((p.done / p.total) * 100) : 0;
  });

  private timer: ReturnType<typeof setTimeout> | null = null;
  private pollFailures = 0;
  private destroyed = false;

  ngOnInit(): void {
    this.destroyRef.onDestroy(() => {
      this.destroyed = true;
      this.stopPolling();
    });
    void this.refresh();
  }

  confirmStart(s: AuthorInfoStatus): void {
    this.confirmation.confirm({
      header: this.t.translate('tsundoku.authors.fetch.confirmHeader'),
      message: this.t.translate('tsundoku.authors.fetch.confirmMessage', {count: s.missing}),
      icon: 'pi pi-images',
      acceptLabel: this.t.translate('tsundoku.authors.fetch.confirmAccept'),
      rejectLabel: this.t.translate('common.cancel'),
      rejectButtonStyleClass: 'p-button-outlined',
      accept: () => void this.start(),
    });
  }

  private async start(): Promise<void> {
    this.starting.set(true);
    try {
      this.apply(await this.service.start());
    } catch (error) {
      this.feedback.error('tsundoku.authors.fetch.toast.failed', error);
    } finally {
      this.starting.set(false);
    }
  }

  private async refresh(): Promise<void> {
    this.timer = null;
    try {
      const next = await this.service.status();
      this.pollFailures = 0;
      this.apply(next);
    } catch {
      // During a run, a blip (a restart, a dropped connection) shouldn't hide the progress: retry.
      // On first load, or after several failures in a row, it's no permission or the backend is down.
      const running = !!this.status()?.progress.running;
      if (running && ++this.pollFailures < MAX_POLL_FAILURES) {
        this.schedule();
        return;
      }
      this.stopPolling();
      this.status.set(null);
    }
  }

  /** The next poll starts only after this one has answered, so slow answers never overlap. */
  private schedule(): void {
    if (!this.timer && !this.destroyed) {
      this.timer = setTimeout(() => void this.refresh(), POLL_MS);
    }
  }

  private apply(next: AuthorInfoStatus): void {
    const wasRunning = !!this.status()?.progress.running;
    this.status.set(next);
    if (next.progress.running) {
      this.schedule();
    }
    if (!next.progress.running) {
      this.stopPolling();
      if (wasRunning) {
        this.finished.emit();
        const p = next.progress;
        // A quota or key stop ends the run early and leaves the rest for later (hl-67n.24).
        const leftForLater = p.hardcoverStopped !== null && p.hardcoverStopped !== 'NOT_CONFIGURED' && p.done < p.total;
        if (leftForLater) {
          this.feedback.show('warn', 'tsundoku.authors.fetch.toast.stopped',
            {updated: p.updated, done: p.done, total: p.total, left: p.total - p.done});
        } else {
          this.feedback.show(p.hardcoverStopped ? 'warn' : 'success', 'tsundoku.authors.fetch.toast.done',
            {updated: p.updated, total: p.total, notFound: p.notFound});
        }
      }
    }
  }

  private stopPolling(): void {
    if (this.timer) {
      clearTimeout(this.timer);
      this.timer = null;
    }
  }
}
