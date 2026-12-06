import {Component, computed, DestroyRef, inject, OnInit, signal} from '@angular/core';
import {FormsModule} from '@angular/forms';
import {RouterLink} from '@angular/router';
import {TranslocoDirective, TranslocoService} from '@jsverse/transloco';
import {ConfirmationService} from '@openng/optimus-ui/api';
import {Button} from '@openng/optimus-ui/button';
import {Checkbox} from '@openng/optimus-ui/checkbox';
import {DynamicDialogRef} from '@openng/optimus-ui/dynamicdialog';
import {ProgressBar} from '@openng/optimus-ui/progressbar';
import {RadioButton} from '@openng/optimus-ui/radiobutton';
import {Tag} from '@openng/optimus-ui/tag';
import {QueryClient} from '@tanstack/angular-query';

import {injectBookActionFeedback} from '../../book/service/book-action-feedback';
import {invalidateAuthorCollections} from '../../author/data/author-query-cache';
import {
  afterMerge, Band, bandOf, defaultChoice, DuplicateGroup, groupKey, GroupChoice, mergeRequest, MergeAuthorsRequest,
} from './author-duplicates';
import {AuthorDuplicatesService} from './author-duplicates.service';

/**
 * Tsundoku (hl-67n.104): authors that look like one person entered more than once, surest first.
 * Each group keeps one author (pick which) and folds the ticked others into it; their books, bio
 * and Hardcover link come along. "Not the same" hides the group for good.
 */
@Component({
  selector: 'app-combine-authors',
  imports: [Button, Checkbox, FormsModule, ProgressBar, RadioButton, RouterLink, Tag, TranslocoDirective],
  templateUrl: './combine-authors.component.html',
  styleUrls: ['./combine-authors.component.scss'],
})
export class CombineAuthorsComponent implements OnInit {
  private readonly dialogRef = inject(DynamicDialogRef);
  private readonly destroyRef = inject(DestroyRef);
  private readonly service = inject(AuthorDuplicatesService);
  private readonly confirmationService = inject(ConfirmationService);
  private readonly queryClient = inject(QueryClient);
  private readonly t = inject(TranslocoService);
  private readonly feedback = injectBookActionFeedback();

  readonly state = signal<'loading' | 'ready' | 'error'>('loading');
  readonly groups = signal<readonly DuplicateGroup[]>([]);
  readonly choices = signal<ReadonlyMap<string, GroupChoice>>(new Map());
  readonly progress = signal<number | null>(null);
  readonly working = signal<ReadonlySet<string>>(new Set());
  readonly sureGroups = computed(() => this.groups().filter(g => bandOf(g.confidence) === 'sure'));
  readonly isBusy = computed(() => this.progress() !== null);
  private changed = false;
  private closed = false;

  ngOnInit(): void {
    void this.load();
  }

  async load(): Promise<void> {
    this.state.set('loading');
    try {
      this.groups.set(await this.service.suggestions());
      this.choices.set(new Map());
      this.state.set('ready');
    } catch (error) {
      this.state.set('error');
      this.feedback.error('tsundoku.authors.combine.toast.loadFailed', error);
    }
  }

  readonly key = groupKey;

  band(g: DuplicateGroup): Band {
    return bandOf(g.confidence);
  }

  severity(g: DuplicateGroup): 'success' | 'info' | 'warn' {
    const band = this.band(g);
    if (band === 'sure') return 'success';
    return band === 'likely' ? 'info' : 'warn';
  }

  choice(g: DuplicateGroup): GroupChoice {
    return this.choices().get(groupKey(g)) ?? defaultChoice(g);
  }

  keptName(g: DuplicateGroup): string {
    const keepId = this.choice(g).keepId;
    return g.authors.find(a => a.id === keepId)?.name ?? '';
  }

  setKeep(g: DuplicateGroup, keepId: number): void {
    const current = this.choice(g);
    const excluded = new Set(current.excluded);
    excluded.delete(keepId);
    this.setChoice(g, {keepId, excluded});
  }

  isIncluded(g: DuplicateGroup, authorId: number): boolean {
    return !this.choice(g).excluded.has(authorId);
  }

  setIncluded(g: DuplicateGroup, authorId: number, included: boolean): void {
    const current = this.choice(g);
    const excluded = new Set(current.excluded);
    if (included) excluded.delete(authorId); else excluded.add(authorId);
    this.setChoice(g, {...current, excluded});
  }

  canCombine(g: DuplicateGroup): boolean {
    return mergeRequest(g, this.choice(g)) !== null;
  }

  isWorking(g: DuplicateGroup): boolean {
    return this.working().has(groupKey(g));
  }

  async combineOne(g: DuplicateGroup): Promise<void> {
    const request = mergeRequest(g, this.choice(g));
    if (request && await this.combine(g, request)) {
      this.feedback.show('success', 'tsundoku.authors.combine.toast.combined', {name: this.nameOf(g, request.keepId), count: request.mergeIds.length});
    }
  }

  confirmCombineSure(): void {
    const sure = this.sureGroups();
    if (!sure.length) return;
    this.confirmationService.confirm({
      header: this.t.translate('tsundoku.authors.combine.confirm.header'),
      message: this.t.translate('tsundoku.authors.combine.confirm.message', {count: sure.length}),
      icon: 'pi pi-info-circle',
      acceptLabel: this.t.translate('tsundoku.authors.combine.confirm.accept'),
      rejectLabel: this.t.translate('common.cancel'),
      rejectButtonProps: {severity: 'secondary'},
      accept: () => void this.combineMany(sure),
    });
  }

  async dismiss(g: DuplicateGroup): Promise<void> {
    this.setWorking(g, true);
    try {
      await this.service.dismiss(g.authors.map(a => a.id));
      this.groups.update(list => list.filter(x => x !== g));
    } catch (error) {
      this.feedback.error('tsundoku.authors.combine.toast.dismissFailed', error);
    } finally {
      this.setWorking(g, false);
    }
  }

  closeDialog(): void {
    this.closed = true;
    if (this.changed) void invalidateAuthorCollections(this.queryClient);
    this.dialogRef.close();
  }

  private async combineMany(list: readonly DuplicateGroup[]): Promise<void> {
    this.progress.set(0);
    let done = 0;
    let failed = 0;
    for (const g of list) {
      if (this.closed || this.destroyRef.destroyed) break;
      // An earlier combine in this run may have taken authors out of this group.
      const current = this.groups().find(x => groupKey(x) === groupKey(g));
      const request = current ? mergeRequest(current, this.choice(current)) : null;
      if (current && request) {
        if (await this.combine(current, request, false)) done++; else failed++;
      }
      this.progress.set(((done + failed) / list.length) * 100);
    }
    this.progress.set(null);
    if (done) this.feedback.show('success', 'tsundoku.authors.combine.toast.combinedMany', {count: done});
    if (failed) this.feedback.show('error', 'tsundoku.authors.combine.toast.combineFailedMany', {count: failed});
  }

  private async combine(g: DuplicateGroup, request: MergeAuthorsRequest, reportError = true): Promise<boolean> {
    this.setWorking(g, true);
    try {
      await this.service.merge(request);
      this.changed = true;
      this.groups.update(list => afterMerge(list, request));
      return true;
    } catch (error) {
      if (reportError) this.feedback.error('tsundoku.authors.combine.toast.combineFailed', error);
      return false;
    } finally {
      this.setWorking(g, false);
    }
  }

  private nameOf(g: DuplicateGroup, id: number): string {
    return g.authors.find(a => a.id === id)?.name ?? '';
  }

  private setChoice(g: DuplicateGroup, choice: GroupChoice): void {
    this.choices.update(current => new Map(current).set(groupKey(g), choice));
  }

  private setWorking(g: DuplicateGroup, on: boolean): void {
    this.working.update(current => {
      const next = new Set(current);
      if (on) next.add(groupKey(g)); else next.delete(groupKey(g));
      return next;
    });
  }
}
