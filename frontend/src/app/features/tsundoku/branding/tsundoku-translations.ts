import {Translation} from '@jsverse/transloco';

/**
 * Tsundoku: our changes to upstream's strings, made as the translations load instead of in the
 * language files, so upstream merges of those files stay clean (hl-67n.106.1.10, Jarod 12-10).
 *
 * - The app's name: "Grimmory" becomes "Tsundoku" in every language. Our own strings (the top-level
 *   `tsundoku` key) are left alone: where they say Grimmory, they mean the project we forked.
 * - English wording that testers found unclear.
 */
const EN_OVERRIDES: Record<string, string> = {
  // Only the forced first-sign-in change uses this page; it didn't say the change was required.
  'shared.changePassword.subtitle': 'Choose your own password to continue. This is needed once, at your first sign-in.',
  // Add User didn't say the new user must change the password it is given.
  'settingsUsers.createDialog.footerInfo':
    'All fields are required. The user chooses their own password the first time they sign in.',
};

const NAME = /\bGrimmory\b/g;

/** A language file: nested objects whose leaves are strings. */
type TranslationNode = string | number | boolean | null | TranslationTree;
interface TranslationTree {
  readonly [key: string]: TranslationNode;
}

function rename(node: TranslationNode): TranslationNode {
  if (typeof node === 'string') return node.replace(NAME, 'Tsundoku');
  if (node !== null && typeof node === 'object') {
    return Object.fromEntries(Object.entries(node).map(([k, v]) => [k, rename(v)]));
  }
  return node;
}

/** The tree with the string at `keys` replaced; unchanged if upstream has moved or removed that key. */
function withText(tree: TranslationTree, keys: readonly string[], text: string): TranslationTree {
  if (keys.length === 0) return tree;
  const [key, ...rest] = keys;
  if (!(key in tree)) return tree;
  const node = tree[key];
  if (rest.length === 0) return typeof node === 'string' ? {...tree, [key]: text} : tree;
  return node !== null && typeof node === 'object' ? {...tree, [key]: withText(node, rest, text)} : tree;
}

export function tsundokuTranslations(translation: Translation, lang: string): Translation {
  const tree: TranslationTree = translation;
  let out: TranslationTree = Object.fromEntries(
    Object.entries(tree).map(([key, value]) => [key, key === 'tsundoku' ? value : rename(value)]));
  if (lang === 'en') {
    for (const [path, text] of Object.entries(EN_OVERRIDES)) out = withText(out, path.split('.'), text);
  }
  return out;
}
