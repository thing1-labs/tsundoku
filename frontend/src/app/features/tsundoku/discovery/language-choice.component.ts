import {Component, computed, inject, input, output} from '@angular/core';
import {FormsModule} from '@angular/forms';
import {TranslocoDirective, TranslocoService} from '@jsverse/transloco';
import {Checkbox} from '@openng/optimus-ui/checkbox';
import {Select} from '@openng/optimus-ui/select';

import {UserService} from '../../settings/user-management/user.service';
import {PageLanguages} from './discovery.models';

export interface LanguageChoice {
  language: string;
  international: boolean;
}

/**
 * Tsundoku (hl-67n.25): which language an author or series page shows, and a box to show the
 * other languages too. The choice is saved for the user and the page reloads with it.
 */
@Component({
  selector: 'app-language-choice',
  imports: [FormsModule, TranslocoDirective, Checkbox, Select],
  template: `
    <ng-container *transloco="let t; prefix: 'tsundoku.discover.languages'">
      <div class="language-choice">
        <p-select [options]="options()" [ngModel]="languages().language" (ngModelChange)="choose($event, languages().international)"
                  optionLabel="label" optionValue="value" size="small" appendTo="body" [ariaLabel]="t('label')" />
        <span class="international">
          <p-checkbox [binary]="true" [ngModel]="languages().international"
                      (ngModelChange)="choose(languages().language, $event)" [inputId]="id()" />
          <label [for]="id()">{{ t('international') }}</label>
        </span>
        @if (!languages().international && languages().hidden > 0) {
          <span class="hidden-count">{{ t('hidden', {count: languages().hidden}) }}</span>
        }
      </div>
    </ng-container>
  `,
  styles: [`
    .language-choice { display: inline-flex; flex-wrap: wrap; align-items: center; gap: 0.4rem 0.75rem; }
    .international { display: inline-flex; align-items: center; gap: 0.4rem; }
    .international label { cursor: pointer; }
    .hidden-count { color: var(--p-text-muted-color, var(--text-color-secondary)); font-size: 0.875rem; }
  `],
})
export class LanguageChoiceComponent {
  private readonly userService = inject(UserService);
  private readonly transloco = inject(TranslocoService);
  readonly languages = input.required<PageLanguages>();
  /** Unique per page, for the checkbox label. */
  readonly id = input('languageInternational');
  readonly changed = output<LanguageChoice>();

  readonly options = computed(() => {
    const l = this.languages();
    const codes = Object.keys(l.available);
    if (!codes.includes(l.language)) codes.unshift(l.language);
    const names = displayNames(this.transloco.getActiveLang());
    return codes.map(code => ({
      value: code,
      label: l.available[code] ? `${names(code)} (${l.available[code]})` : names(code),
    }));
  });

  choose(language: string, international: boolean): void {
    const user = this.userService.getCurrentUser();
    if (user) {
      user.userSettings.tsundokuLanguage = language;
      user.userSettings.tsundokuInternational = international;
      this.userService.updateUserSetting(user.id, 'tsundokuLanguage', language);
      this.userService.updateUserSetting(user.id, 'tsundokuInternational', international);
    }
    this.changed.emit({language, international});
  }
}

/** "fr" → "French" in the UI's language; the code itself where the browser doesn't know it. */
export function displayNames(uiLanguage: string): (code: string) => string {
  let names: Intl.DisplayNames | null = null;
  try {
    names = new Intl.DisplayNames([uiLanguage, 'en'], {type: 'language'});
  } catch {
    names = null;
  }
  return code => {
    try {
      return names?.of(code) ?? code;
    } catch {
      return code;
    }
  };
}
