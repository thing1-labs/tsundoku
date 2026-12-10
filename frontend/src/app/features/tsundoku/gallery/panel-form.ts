import {Detail, SettingSpec, SettingsUpdate, SettingValue} from './gallery.service';

/**
 * hl-67n.105: the editable copy of one integration's settings. Secrets start empty: the server only
 * says whether each is set, and an empty field on save means "keep".
 */
export interface PanelDraft {
  values: Record<string, SettingValue>;
  secrets: Record<string, string>;
  clear: Record<string, boolean>;
  sources: Record<string, boolean>;
}

export function draftFrom(d: Detail): PanelDraft {
  return {
    values: {...d.values},
    secrets: {},
    clear: {},
    sources: {...d.sources},
  };
}

/** What changed, in the shape the server takes; only changed keys are sent. */
export function toUpdate(d: Detail, draft: PanelDraft): SettingsUpdate {
  const values: Record<string, SettingValue> = {};
  for (const s of d.manifest.settings ?? []) {
    if (s.type === 'secret') continue;
    const now = normalise(s, draft.values[s.key]);
    if (now !== (d.values[s.key] ?? null)) values[s.key] = now;
  }
  const secrets: Record<string, string> = {};
  for (const [k, v] of Object.entries(draft.secrets)) {
    if (v !== '') secrets[k] = v;
  }
  for (const [k, on] of Object.entries(draft.clear)) {
    if (on) secrets[k] = '';
  }
  const sources: Record<string, boolean> = {};
  for (const [k, on] of Object.entries(draft.sources)) {
    if (on !== d.sources[k]) sources[k] = on;
  }
  const update: SettingsUpdate = {};
  if (Object.keys(values).length) update.values = values;
  if (Object.keys(secrets).length) update.secrets = secrets;
  if (Object.keys(sources).length) update.sources = sources;
  return update;
}

export function isEmptyUpdate(u: SettingsUpdate): boolean {
  return !u.values && !u.secrets && !u.sources;
}

/** Inputs give strings; the server wants numbers for int and library, and null for an emptied field. */
export function normalise(s: SettingSpec, v: SettingValue | undefined): SettingValue {
  if (v === undefined || v === null || v === '') return null;
  if (s.type === 'int' || s.type === 'library') {
    const n = typeof v === 'number' ? v : Number(v);
    return Number.isFinite(n) ? n : null;
  }
  if (s.type === 'bool') return v === true || v === 'true';
  return typeof v === 'string' ? v.trim() : String(v);
}

/** A message key for a value the server would refuse, or null; the server checks again. */
export function problem(s: SettingSpec, v: SettingValue | undefined): string | null {
  const n = normalise(s, v);
  if (n === null) return s.optional === true || s.type === 'bool' ? null : 'required';
  if (s.type === 'int') {
    if (typeof n !== 'number' || !Number.isInteger(n)) return 'wholeNumber';
    if (s.min !== null && n < s.min) return 'tooSmall';
    if (s.max !== null && n > s.max) return 'tooLarge';
  }
  if (s.type === 'enum' && !(s.options ?? []).includes(String(n))) return 'notAnOption';
  return null;
}
