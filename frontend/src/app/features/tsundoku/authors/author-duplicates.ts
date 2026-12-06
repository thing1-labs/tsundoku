/**
 * Tsundoku: "Combine duplicate authors" (hl-67n.104). The server finds and ranks the groups; this
 * is what the dialog does with them: which band a group is in, what a combine sends, and the list
 * after a combine.
 */
export type DuplicateReason = 'SAME_HARDCOVER' | 'SAME_NAME' | 'REORDERED' | 'SUFFIX' | 'MIDDLE_NAME' | 'INITIALS' | 'TYPO';

export interface DuplicateAuthor {
  id: number;
  name: string;
  books: number;
  hardcoverId: string | null;
}

export interface DuplicateGroup {
  confidence: number;
  reason: DuplicateReason;
  /** The one to keep first. */
  authors: DuplicateAuthor[];
}

export interface MergeAuthorsRequest {
  keepId: number;
  mergeIds: number[];
}

export type Band = 'sure' | 'likely' | 'possible';

/** "Sure" is what may be combined in bulk: the same name spelled differently, or one Hardcover author. */
export const SURE_MIN = 95;
const LIKELY_MIN = 80;

export function bandOf(confidence: number): Band {
  if (confidence >= SURE_MIN) return 'sure';
  return confidence >= LIKELY_MIN ? 'likely' : 'possible';
}

export interface GroupChoice {
  keepId: number;
  /** Authors left out of this combine. */
  excluded: ReadonlySet<number>;
}

export function defaultChoice(group: DuplicateGroup): GroupChoice {
  return {keepId: group.authors[0].id, excluded: new Set()};
}

/** Null when nothing would be combined: everything but the kept author is left out. */
export function mergeRequest(group: DuplicateGroup, choice: GroupChoice): MergeAuthorsRequest | null {
  const mergeIds = group.authors.map(a => a.id).filter(id => id !== choice.keepId && !choice.excluded.has(id));
  return mergeIds.length ? {keepId: choice.keepId, mergeIds} : null;
}

/**
 * The list after a combine: the combined authors are gone everywhere, the kept one carries their
 * books, and a group with fewer than two authors left is dropped.
 */
export function afterMerge(groups: readonly DuplicateGroup[], request: MergeAuthorsRequest): DuplicateGroup[] {
  const gone = new Set(request.mergeIds);
  const moved = groups.flatMap(g => g.authors).filter(a => gone.has(a.id))
    .reduce((seen, a) => seen.set(a.id, a.books), new Map<number, number>());
  const addedBooks = [...moved.values()].reduce((sum, n) => sum + n, 0);
  return groups
    .map(g => ({
      ...g,
      authors: g.authors.filter(a => !gone.has(a.id))
        .map(a => a.id === request.keepId ? {...a, books: a.books + addedBooks} : a),
    }))
    .filter(g => g.authors.length > 1);
}

export function groupKey(group: DuplicateGroup): string {
  return group.authors.map(a => a.id).sort((x, y) => x - y).join('-');
}
