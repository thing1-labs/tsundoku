/**
 * Tsundoku (hl-67n.101): the destination BookDrop proposes for each file, so a file Tsumu
 * delivered is ready to import without picking a library and a folder by hand.
 */
export interface FileDestination {
  fileId: number;
  libraryId: number;
  /** Null when the library has several folders and none holds this format yet. */
  pathId: number | null;
  audiobook: boolean;
  why: 'REQUESTED' | 'MAIN';
}

interface LibraryLike {
  id?: number | null;
  paths: {id?: number | null; path: string}[];
}

/** The fields of a BookDrop row this fills in. */
export interface DestinationTarget {
  selected: boolean;
  selectedLibraryId: string | null;
  selectedPathId: string | null;
  availablePaths: {id: string; name: string}[];
}

/**
 * Fills in library and folder; a row that ends up with both starts ticked. A library the page
 * does not know (removed since, or not visible) is left alone.
 */
export function applyDestination(target: DestinationTarget, destination: FileDestination | undefined, libraries: readonly LibraryLike[]): void {
  const library = destination ? libraries.find(l => l.id === destination.libraryId) : undefined;
  if (!destination || !library) return;
  target.selectedLibraryId = String(destination.libraryId);
  target.availablePaths = library.paths.map(p => ({id: String(p.id ?? ''), name: p.path}));
  const only = target.availablePaths.length === 1 ? target.availablePaths[0].id : null;
  const proposed = destination.pathId != null ? String(destination.pathId) : only;
  target.selectedPathId = proposed != null && target.availablePaths.some(p => p.id === proposed) ? proposed : null;
  target.selected = target.selectedPathId != null;
}
