import {Component, computed, inject, input, OnInit, signal} from '@angular/core';
import {FormsModule} from '@angular/forms';
import {TranslocoDirective, TranslocoService} from '@jsverse/transloco';
import {Select} from '@openng/optimus-ui/select';

import {injectBookActionFeedback} from '../../book/service/book-action-feedback';
import {ImportDestinationsService, LibrarySettings} from '../bookdrop/import-destinations.service';

interface LibraryOption {
  label: string;
  /** Null: the main library. */
  value: number | null;
}

/**
 * Tsundoku (hl-67n.101): which library a user's requests are imported into, and, for admins, the
 * main library everything else goes to. Hidden while there is nothing to choose: one library.
 */
@Component({
  selector: 'app-library-choice',
  imports: [FormsModule, Select, TranslocoDirective],
  template: `
    <ng-container *transloco="let t; prefix: 'tsundoku.wants.libraries'">
      @if (settings(); as s) {
        @if (s.choices.length > 1 || (admin() && allCount() > 1)) {
          <div class="library-choice">
            @if (s.choices.length > 1) {
              <div class="setting">
                <label for="my-request-library">{{ t('mine') }}</label>
                <p-select inputId="my-request-library" size="small" appendTo="body" [options]="mineOptions()"
                          optionLabel="label" optionValue="value" [ngModel]="s.mine" (ngModelChange)="setMine($event)" />
              </div>
            }
            @if (admin() && allCount() > 1) {
              <div class="setting">
                <label for="main-library">{{ t('main') }}</label>
                <p-select inputId="main-library" size="small" appendTo="body" [options]="mainOptions()"
                          optionLabel="label" optionValue="value" [ngModel]="s.main" (ngModelChange)="setMain($event)" />
              </div>
            }
            <span class="meta">{{ t('help') }}</span>
          </div>
        }
      }
    </ng-container>
  `,
  styles: [`
    .library-choice {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 0.5rem 1.25rem;
      margin-bottom: 0.75rem;
    }

    .setting {
      display: flex;
      align-items: center;
      gap: 0.5rem;
      font-size: 0.875rem;
    }

    .meta {
      flex-basis: 100%;
      font-size: 0.8rem;
      color: var(--p-text-muted-color);
    }
  `],
})
export class LibraryChoiceComponent implements OnInit {
  private readonly service = inject(ImportDestinationsService);
  private readonly t = inject(TranslocoService);
  private readonly feedback = injectBookActionFeedback();

  readonly admin = input(false);
  readonly settings = signal<LibrarySettings | null>(null);

  /** An admin sees every library, so their choices are all of them. */
  readonly allCount = computed(() => this.settings()?.choices.length ?? 0);
  readonly mainName = computed(() => {
    const s = this.settings();
    return s?.choices.find(c => c.id === s.main)?.name ?? '';
  });
  readonly mineOptions = computed((): LibraryOption[] => [
    {label: this.t.translate('tsundoku.wants.libraries.mainOption', {name: this.mainName()}), value: null},
    ...(this.settings()?.choices ?? []).filter(c => c.id !== this.settings()?.main).map(c => ({label: c.name, value: c.id})),
  ]);
  readonly mainOptions = computed(() => (this.settings()?.choices ?? []).map(c => ({label: c.name, value: c.id})));

  ngOnInit(): void {
    void this.load();
  }

  async load(): Promise<void> {
    try {
      this.settings.set(await this.service.settings());
    } catch {
      // Nothing to show: the page works without it.
      this.settings.set(null);
    }
  }

  async setMine(libraryId: number | null): Promise<void> {
    await this.save(() => this.service.setMine(libraryId), {mine: libraryId});
  }

  async setMain(libraryId: number): Promise<void> {
    await this.save(() => this.service.setMain(libraryId), {main: libraryId});
  }

  private async save(call: () => Promise<void>, patch: Partial<LibrarySettings>): Promise<void> {
    const before = this.settings();
    if (!before) return;
    this.settings.set({...before, ...patch});
    try {
      await call();
    } catch (error) {
      this.settings.set(before);
      this.feedback.error('tsundoku.wants.libraries.toast.saveFailed', error);
    }
  }
}
