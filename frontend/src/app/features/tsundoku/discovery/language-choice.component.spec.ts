import {TestBed} from '@angular/core/testing';
import {afterEach, describe, expect, it, vi} from 'vitest';

import {getTranslocoModule} from '../../../core/testing/transloco-testing';
import {UserService} from '../../settings/user-management/user.service';
import {PageLanguages} from './discovery.models';
import {displayNames, LanguageChoice, LanguageChoiceComponent} from './language-choice.component';

/** hl-67n.25: the language picker on author and series pages. */
describe('LanguageChoiceComponent', () => {
  const user = {id: 4, userSettings: {} as Record<string, unknown>};
  const userService = {getCurrentUser: vi.fn(() => user), updateUserSetting: vi.fn()};

  afterEach(() => {
    vi.clearAllMocks();
    user.userSettings = {};
    TestBed.resetTestingModule();
  });

  function create(languages: PageLanguages) {
    TestBed.configureTestingModule({
      imports: [LanguageChoiceComponent, getTranslocoModule({translocoConfig: {reRenderOnLangChange: false}})],
      providers: [{provide: UserService, useValue: userService}],
    });
    const fixture = TestBed.createComponent(LanguageChoiceComponent);
    fixture.componentRef.setInput('languages', languages);
    return fixture.componentInstance;
  }

  it('offers the languages the books come in, with counts, and the current one even without books', () => {
    const c = create({language: 'sv', international: false, hidden: 3, available: {fr: 3, en: 1}});
    expect(c.options().map(o => o.value)).toEqual(['sv', 'fr', 'en']);
    expect(c.options()[1].label).toBe('French (3)');
    expect(c.options()[0].label).toBe('Swedish');
  });

  it('saves the choice for the user and tells the page', () => {
    const c = create({language: 'en', international: false, hidden: 2, available: {en: 5}});
    const seen: LanguageChoice[] = [];
    c.changed.subscribe(choice => seen.push(choice));

    c.choose('en', true);

    expect(seen).toEqual([{language: 'en', international: true}]);
    expect(userService.updateUserSetting).toHaveBeenCalledWith(4, 'tsundokuLanguage', 'en');
    expect(userService.updateUserSetting).toHaveBeenCalledWith(4, 'tsundokuInternational', true);
    expect(user.userSettings['tsundokuInternational']).toBe(true);
  });

  it('falls back to the code for a language the browser cannot name', () => {
    expect(displayNames('en')('qqq')).toBe('qqq');
  });
});
