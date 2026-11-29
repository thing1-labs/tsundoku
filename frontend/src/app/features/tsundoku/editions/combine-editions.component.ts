import {Component, computed, DestroyRef, inject, OnInit, signal} from '@angular/core';
import {TranslocoDirective, TranslocoService} from '@jsverse/transloco';
import {ConfirmationService} from '@openng/optimus-ui/api';
import {Button} from '@openng/optimus-ui/button';
import {DynamicDialogConfig, DynamicDialogRef} from '@openng/optimus-ui/dynamicdialog';
import {ProgressBar} from '@openng/optimus-ui/progressbar';
import {Tag} from '@openng/optimus-ui/tag';
import {injectMutation} from '@tanstack/angular-query';

import {CoverComponent} from '../../../shared/components/cover/cover.component';
import {UrlHelperService} from '../../../shared/service/url-helper.service';
import {injectBookActionFeedback} from '../../book/service/book-action-feedback';
import {EditionBook, EditionSuggestion} from './edition.models';
import {EditionService} from './edition.service';

/**
 * Tsundoku F5: review audiobooks and ebooks in a library that look like the same work and
 * combine them into one book. Nothing moves on disk.
 */
@Component({
  selector: 'app-combine-editions',
  imports: [Button, ProgressBar, Tag, TranslocoDirective, CoverComponent],
  templateUrl: './combine-editions.component.html',
  styleUrls: ['./combine-editions.component.scss'],
})
export class CombineEditionsComponent implements OnInit {
  private readonly config = inject<DynamicDialogConfig<{libraryId: number}>>(DynamicDialogConfig);
  private readonly dialogRef = inject(DynamicDialogRef);
  private readonly destroyRef = inject(DestroyRef);
  private readonly editionService = inject(EditionService);
  private readonly confirmationService = inject(ConfirmationService);
  private readonly t = inject(TranslocoService);
  readonly urlHelper = inject(UrlHelperService);
  private readonly feedback = injectBookActionFeedback();

  private readonly combineMutation = injectMutation(() => this.editionService.combine());

  readonly state = signal<'loading' | 'ready' | 'error'>('loading');
  readonly suggestions = signal<readonly EditionSuggestion[]>([]);
  readonly progress = signal<number | null>(null);
  readonly working = signal<ReadonlySet<string>>(new Set());
  readonly sureMatches = computed(() => this.suggestions().filter(s => s.confidence === 'HIGH' && !s.ambiguous));
  readonly isBusy = computed(() => this.progress() !== null);
  private closed = false;

  ngOnInit(): void {
    void this.load();
  }

  async load(): Promise<void> {
    this.state.set('loading');
    try {
      // SAFETY: CombineEditionsLauncherService always opens this dialog with data {libraryId}.
      this.suggestions.set(await this.editionService.suggestions(this.config.data!.libraryId));
      this.state.set('ready');
    } catch (error) {
      this.state.set('error');
      this.feedback.error('tsundoku.editions.toast.loadFailed', error);
    }
  }

  key(s: EditionSuggestion): string {
    return `${s.audiobook.id}-${s.ebook.id}`;
  }

  isWorking(s: EditionSuggestion): boolean {
    return this.working().has(this.key(s));
  }

  seriesLabel(book: EditionBook): string | null {
    if (!book.seriesName) return null;
    return book.seriesNumber != null ? `${book.seriesName} #${book.seriesNumber}` : book.seriesName;
  }

  async combineOne(s: EditionSuggestion): Promise<void> {
    if (await this.combine(s)) {
      this.feedback.show('success', 'tsundoku.editions.toast.combined', {title: s.ebook.title ?? ''});
    }
  }

  confirmCombineSure(): void {
    const sure = this.sureMatches();
    if (!sure.length) return;
    this.confirmationService.confirm({
      header: this.t.translate('tsundoku.editions.confirm.header'),
      message: this.t.translate('tsundoku.editions.confirm.message', {count: sure.length}),
      icon: 'pi pi-info-circle',
      acceptLabel: this.t.translate('tsundoku.editions.confirm.accept'),
      rejectLabel: this.t.translate('common.cancel'),
      rejectButtonProps: {severity: 'secondary'},
      accept: () => void this.combineMany(sure),
    });
  }

  async dismiss(s: EditionSuggestion): Promise<void> {
    this.setWorking(s, true);
    try {
      await this.editionService.dismiss({ebookBookId: s.ebook.id, audiobookBookId: s.audiobook.id});
      this.suggestions.update(list => list.filter(x => x !== s));
    } catch (error) {
      this.feedback.error('tsundoku.editions.toast.dismissFailed', error);
    } finally {
      this.setWorking(s, false);
    }
  }

  closeDialog(): void {
    this.closed = true;
    this.dialogRef.close();
  }

  private async combineMany(list: readonly EditionSuggestion[]): Promise<void> {
    this.progress.set(0);
    let done = 0;
    let failed = 0;
    for (const s of list) {
      if (this.closed || this.destroyRef.destroyed) break;
      if (await this.combine(s, false)) {
        done++;
      } else {
        failed++;
      }
      this.progress.set(((done + failed) / list.length) * 100);
    }
    this.progress.set(null);
    if (done) this.feedback.show('success', 'tsundoku.editions.toast.combinedMany', {count: done});
    if (failed) this.feedback.show('error', 'tsundoku.editions.toast.combineFailedMany', {count: failed});
  }

  /** Combines one pair and drops every suggestion that involved either book. */
  private async combine(s: EditionSuggestion, reportError = true): Promise<boolean> {
    this.setWorking(s, true);
    try {
      await this.combineMutation.mutateAsync({ebookBookId: s.ebook.id, audiobookBookId: s.audiobook.id});
      const used = new Set([s.ebook.id, s.audiobook.id]);
      this.suggestions.update(list => list.filter(x => !used.has(x.ebook.id) && !used.has(x.audiobook.id)));
      return true;
    } catch (error) {
      if (reportError) this.feedback.error('tsundoku.editions.toast.combineFailed', error);
      return false;
    } finally {
      this.setWorking(s, false);
    }
  }

  private setWorking(s: EditionSuggestion, on: boolean): void {
    this.working.update(current => {
      const next = new Set(current);
      if (on) next.add(this.key(s)); else next.delete(this.key(s));
      return next;
    });
  }
}
