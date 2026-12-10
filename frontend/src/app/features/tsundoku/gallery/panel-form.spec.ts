import {describe, expect, it} from 'vitest';

import {Detail, SettingSpec} from './gallery.service';
import {draftFrom, isEmptyUpdate, problem, toUpdate} from './panel-form';

const spec = (key: string, type: SettingSpec['type'], extra: Partial<SettingSpec> = {}): SettingSpec => ({
  key, type, label: key, help: null, default: null, optional: null, min: null, max: null, options: null, ...extra,
});

const detail: Detail = {
  integration: {id: 1, manifestId: 'demo', name: 'Demo', version: '1.0.0', kind: 'service', official: true, enabled: true,
    tokenHint: 'abcd', lastCheckIn: null, installedAt: '2026-12-08T00:00:00Z', comingSoon: false},
  manifest: {id: 'demo', name: 'Demo', version: '1.0.0', kind: 'service', publisher: null, description: null, homepage: null,
    contacts: [], scopes: [], library: null, sources: null, service: null,
    settings: [spec('poll', 'int', {min: 1, max: 10}), spec('url', 'string'), spec('key', 'secret', {optional: true})]},
  values: {poll: 5, url: 'http://a'},
  secretsSet: {key: true},
  sources: {one: true},
  compose: null,
};

describe('panel form (hl-67n.105)', () => {
  it('sends nothing when nothing changed', () => {
    expect(isEmptyUpdate(toUpdate(detail, draftFrom(detail)))).toBe(true);
  });

  it('sends only what changed, numbers as numbers', () => {
    const d = draftFrom(detail);
    d.values['poll'] = '7';
    d.secrets['key'] = 'new';
    d.sources['one'] = false;
    expect(toUpdate(detail, d)).toEqual({values: {poll: 7}, secrets: {key: 'new'}, sources: {one: false}});
  });

  it('clears a secret only when asked; an empty field keeps it', () => {
    const d = draftFrom(detail);
    d.secrets['key'] = '';
    expect(toUpdate(detail, d).secrets).toBeUndefined();
    d.clear['key'] = true;
    expect(toUpdate(detail, d).secrets).toEqual({key: ''});
  });

  it('flags values the server would refuse', () => {
    const poll = spec('poll', 'int', {min: 1, max: 10});
    expect(problem(poll, '0')).toBe('tooSmall');
    expect(problem(poll, '2.5')).toBe('wholeNumber');
    expect(problem(poll, '')).toBe('required');
    expect(problem(spec('x', 'string', {optional: true}), '')).toBeNull();
    expect(problem(spec('e', 'enum', {options: ['a']}), 'b')).toBe('notAnOption');
  });
});
