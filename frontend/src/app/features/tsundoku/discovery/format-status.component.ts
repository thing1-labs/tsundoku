import {Component, computed, inject, input, output, signal} from '@angular/core';
import {TranslocoDirective} from '@jsverse/transloco';
import {Button} from '@openng/optimus-ui/button';
import {Tag} from '@openng/optimus-ui/tag';
import {Tooltip} from '@openng/optimus-ui/tooltip';

import {injectBookActionFeedback} from '../../book/service/book-action-feedback';
import {UserService} from '../../settings/user-management/user.service';
import {BookView, WantFormats} from './discovery.models';
import {DiscoveryService} from './discovery.service';
import {formatLines} from './format-status';

/** Ebook and audiobook, one line each: in your library, asked for, or a button to ask (hl-67n.100). */
@Component({
  selector: 'app-format-status',
  imports: [Button, Tag, Tooltip, TranslocoDirective],
  template: `
    <ng-container *transloco="let t; prefix: 'tsundoku.formats'">
      <div class="format-status" role="list" [attr.aria-label]="t('label')">
        @for (line of lines(); track line.format) {
          <div class="line" role="listitem">
            <i [class]="line.format === 'EBOOK' ? 'pi pi-book' : 'pi pi-headphones'" aria-hidden="true"></i>
            <span class="name">{{ t('name.' + line.format) }}</span>
            @switch (line.state) {
              @case ('owned') {
                <p-tag severity="success" icon="pi pi-check" [value]="t('owned')" />
              }
              @case ('asked') {
                <p-tag [severity]="line.status === 'DECLINED' ? 'danger' : 'info'" [value]="t('status.' + line.status)" />
                @if (line.status === 'DECLINED' || line.status === 'ARRIVED') {
                  <p-button size="small" text [label]="t('askAgain')" [disabled]="busy()" (onClick)="ask(line.ask)" />
                }
              }
              @case ('open') {
                <span class="missing">{{ t('missing') }}</span>
                <p-button size="small" [outlined]="true" severity="secondary" icon="pi pi-heart" [label]="t('want')"
                          [disabled]="busy()" (onClick)="ask(line.ask)"
                          [pTooltip]="isAdmin() ? t('wantTooltipAdmin') : t('wantTooltip')" tooltipPosition="top" />
                @if (isAdmin()) {
                  <p-button size="small" text icon="pi pi-download" [label]="t('get')" [disabled]="busy()"
                            (onClick)="get(line.ask)" [pTooltip]="t('getTooltip')" tooltipPosition="top" />
                }
              }
              @case ('none') {
                <span class="missing">{{ t('none') }}</span>
              }
              @default never;
            }
          </div>
        }
      </div>
    </ng-container>
  `,
  styles: [`
    .format-status { display: flex; flex-direction: column; gap: 0.35rem; margin: 0.5rem 0; }
    .line { display: flex; align-items: center; gap: 0.5rem; min-height: 2rem; }
    .name { min-width: 6rem; font-weight: 600; }
    .missing { color: var(--p-text-muted-color); }
  `],
})
export class FormatStatusComponent {
  private readonly discovery = inject(DiscoveryService);
  private readonly userService = inject(UserService);
  private readonly feedback = injectBookActionFeedback();
  readonly view = input.required<BookView>();
  readonly changed = output<BookView>();

  readonly busy = signal(false);
  readonly isAdmin = computed(() => !!this.userService.currentUser()?.permissions.admin);
  readonly lines = computed(() => formatLines(this.view()));

  ask(formats: WantFormats): Promise<void> {
    return this.run(async () => {
      const w = await this.discovery.want(this.view().book.id, formats);
      this.changed.emit({...this.view(), want: {id: w.id, status: w.status, formats: w.formats, note: w.note}});
      this.feedback.show('success', this.isAdmin() ? 'tsundoku.wants.toast.wanted' : 'tsundoku.wants.toast.requested',
        {title: this.view().book.title ?? ''});
    });
  }

  get(formats: WantFormats): Promise<void> {
    return this.run(async () => {
      const w = await this.discovery.get(this.view().book.id, formats);
      this.changed.emit({...this.view(), want: {id: w.id, status: w.status, formats: w.formats, note: w.note}, openRequests: 0});
      this.feedback.show('success', 'tsundoku.wants.toast.queued', {title: this.view().book.title ?? ''});
    });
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
