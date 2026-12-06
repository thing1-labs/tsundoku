import {Component, computed, inject, input, output, signal} from '@angular/core';
import {RouterLink} from '@angular/router';
import {TranslocoDirective, TranslocoService} from '@jsverse/transloco';
import {MenuItem} from '@openng/optimus-ui/api';
import {Button} from '@openng/optimus-ui/button';
import {SplitButton} from '@openng/optimus-ui/splitbutton';
import {Tag} from '@openng/optimus-ui/tag';
import {Tooltip} from '@openng/optimus-ui/tooltip';

import {UserService} from '../../settings/user-management/user.service';
import {injectBookActionFeedback} from '../../book/service/book-action-feedback';
import {BookView, WantFormats} from './discovery.models';
import {DiscoveryService} from './discovery.service';
import {satisfies} from './owned-formats';

/**
 * Want / Get for one catalogue book, or its state: in library, wanted, queued, declined.
 * Everyone can Want; only admins see Get (and how many others asked for the book).
 */
@Component({
  selector: 'app-want-actions',
  imports: [Button, SplitButton, Tag, Tooltip, RouterLink, TranslocoDirective],
  templateUrl: './want-actions.component.html',
  styleUrls: ['./want-actions.component.scss'],
})
export class WantActionsComponent {
  private readonly discovery = inject(DiscoveryService);
  private readonly userService = inject(UserService);
  private readonly t = inject(TranslocoService);
  readonly view = input.required<BookView>();
  readonly compact = input(false);
  /** The page shows the format lines (hl-67n.100), which offer the missing format themselves. */
  readonly formatsShown = input(false);
  readonly changed = output<BookView>();

  private readonly feedback = injectBookActionFeedback();

  readonly busy = signal(false);
  readonly isAdmin = computed(() => !!this.userService.currentUser()?.permissions.admin);
  readonly owned = computed(() => this.view().owned);
  readonly want = computed(() => this.view().want);

  /** Formats we don't have yet of a book we own (ebook but no audiobook, or the other way round). */
  readonly missingFormat = computed<WantFormats | null>(() => {
    const owned = this.owned();
    if (!owned) return null;
    const book = this.view().book;
    if (!owned.formats.includes('AUDIOBOOK') && book.hasAudiobook) return 'AUDIOBOOK';
    if (!owned.formats.includes('EBOOK') && book.hasEbook) return 'EBOOK';
    return null;
  });

  /** Get stays available for a wanted format the library lacks, even when it has the book in another. */
  readonly canGet = computed(() => {
    const want = this.want();
    if (want?.status === 'QUEUED') return false;
    return want ? !satisfies(this.owned(), want.formats) : !this.owned();
  });

  /** A request for one format, or either, can still become one for both (hl-67n.64). */
  readonly canAskBoth = computed(() => {
    const want = this.want();
    if (!want || (want.status !== 'WANTED' && want.status !== 'QUEUED') || want.formats === 'BOTH') return false;
    const book = this.view().book;
    if (book.hasEbook === false || book.hasAudiobook === false) return false;
    const rest = (['EBOOK', 'AUDIOBOOK'] as const).filter(f => f !== want.formats);
    return rest.some(f => !satisfies(this.owned(), f));
  });

  /** An admin's approved request is widened at once; anyone else's goes back to the admins. */
  askBoth(): Promise<void> {
    return this.isAdmin() && this.want()?.status === 'QUEUED' ? this.doGet('BOTH') : this.doWant('BOTH');
  }

  readonly wantMenu = computed<MenuItem[]>(() => [
    {label: this.t.translate('tsundoku.wants.formats.BOTH'), command: () => void this.doWant('BOTH')},
    {label: this.t.translate('tsundoku.wants.formats.EBOOK'), command: () => void this.doWant('EBOOK')},
    {label: this.t.translate('tsundoku.wants.formats.AUDIOBOOK'), command: () => void this.doWant('AUDIOBOOK')},
  ]);

  readonly getMenu = computed<MenuItem[]>(() => [
    {label: this.t.translate('tsundoku.wants.formats.BOTH'), command: () => void this.doGet('BOTH')},
    {label: this.t.translate('tsundoku.wants.formats.EBOOK'), command: () => void this.doGet('EBOOK')},
    {label: this.t.translate('tsundoku.wants.formats.AUDIOBOOK'), command: () => void this.doGet('AUDIOBOOK')},
  ]);

  async doWant(formats: WantFormats): Promise<void> {
    await this.run(async () => {
      const w = await this.discovery.want(this.view().book.id, formats);
      this.emit({id: w.id, status: w.status, formats: w.formats, note: w.note});
      this.feedback.show('success', this.isAdmin() ? 'tsundoku.wants.toast.wanted' : 'tsundoku.wants.toast.requested',
        {title: this.view().book.title ?? ''});
    });
  }

  async doGet(formats: WantFormats): Promise<void> {
    await this.run(async () => {
      const w = await this.discovery.get(this.view().book.id, formats);
      this.emit({id: w.id, status: w.status, formats: w.formats, note: w.note}, 0);
      this.feedback.show('success', 'tsundoku.wants.toast.queued', {title: this.view().book.title ?? ''});
    });
  }

  async remove(): Promise<void> {
    const want = this.want();
    if (!want) return;
    await this.run(async () => {
      await this.discovery.removeWant(want.id);
      this.emit(null);
    });
  }

  private emit(want: BookView['want'], openRequests?: number): void {
    this.changed.emit({...this.view(), want, openRequests: openRequests ?? this.view().openRequests});
  }

  private async run(action: () => Promise<void>): Promise<void> {
    if (this.busy()) return;
    this.busy.set(true);
    try {
      await action();
    } catch (error) {
      this.feedback.error('tsundoku.wants.toast.failed', error);
    } finally {
      this.busy.set(false);
    }
  }
}
