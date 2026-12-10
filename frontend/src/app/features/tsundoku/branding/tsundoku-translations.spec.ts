import {describe, expect, it} from 'vitest';

import {tsundokuTranslations} from './tsundoku-translations';

describe('tsundokuTranslations', () => {
  const base = {
    settingsUsers: {description: 'Manage Grimmory users.', createDialog: {footerInfo: 'All fields are required to create a user'}},
    shared: {changePassword: {subtitle: 'Update your password'}},
    tsundoku: {about: 'A fork of Grimmory.'},
    other: {word: 'Grimmoryish stays', list: 'Grimmory and Grimmory'},
  };

  it('names the app Tsundoku, but leaves our own strings and longer words alone', () => {
    const t = tsundokuTranslations(base, 'de');
    expect(t['settingsUsers']['description']).toBe('Manage Tsundoku users.');
    expect(t['other']['list']).toBe('Tsundoku and Tsundoku');
    expect(t['other']['word']).toBe('Grimmoryish stays');
    expect(t['tsundoku']['about']).toBe('A fork of Grimmory.');
  });

  it('applies the English wording only to English', () => {
    const en = tsundokuTranslations(base, 'en');
    expect(en['shared']['changePassword']['subtitle']).toContain('first sign-in');
    expect(en['settingsUsers']['createDialog']['footerInfo']).toContain('first time they sign in');
    expect(tsundokuTranslations(base, 'de')['shared']['changePassword']['subtitle']).toBe('Update your password');
  });

  it('skips an override whose key upstream has moved', () => {
    expect(tsundokuTranslations({shared: {}}, 'en')['shared']).toEqual({});
  });

  it('does not change its input', () => {
    tsundokuTranslations(base, 'en');
    expect(base.settingsUsers.description).toBe('Manage Grimmory users.');
    expect(base.shared.changePassword.subtitle).toBe('Update your password');
  });
});
