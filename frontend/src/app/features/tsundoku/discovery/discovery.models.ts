/** Tsundoku F2/F3: shapes of /api/v1/tsundoku/discover and /wants (see DiscoveryDtos.java, WantDtos.java). */

export type EditionFormat = 'EBOOK' | 'AUDIOBOOK' | 'PRINT' | 'UNKNOWN';
/** ANY is whichever is found; BOTH is the ebook and the audiobook. */
export type WantFormats = 'ANY' | 'EBOOK' | 'AUDIOBOOK' | 'BOTH';
/** LISTED: on the list only, not a request (Hardcover imports); Want makes it WANTED. */
export type WantStatus = 'LISTED' | 'WANTED' | 'QUEUED' | 'DECLINED' | 'ARRIVED';
export type ProviderProblem = 'NOT_CONFIGURED' | 'KEY_REJECTED' | 'QUOTA_EXHAUSTED' | 'RATE_LIMITED' | 'USER_LIMIT' | 'UNAVAILABLE';

export interface AuthorRef {
  id: string | null;
  name: string;
}

export interface SeriesRef {
  id: string | null;
  name: string;
  position: number | null;
}

export interface CatalogBook {
  id: string;
  title: string | null;
  subtitle: string | null;
  description: string | null;
  imageUrl: string | null;
  releaseYear: number | null;
  rating: number | null;
  usersCount: number | null;
  authors: AuthorRef[];
  series: SeriesRef[];
  compilation: boolean;
  hasEbook: boolean | null;
  hasAudiobook: boolean | null;
  isbns: string[];
  url: string | null;
  /** Languages its editions come in (ISO 639 codes); empty when unknown (hl-67n.25). */
  languages?: string[];
}

export interface CatalogAuthor {
  id: string;
  name: string;
  bio: string | null;
  imageUrl: string | null;
  booksCount: number | null;
  knownFor: string[];
  url: string | null;
}

export interface CatalogSeries {
  id: string;
  name: string;
  authorName: string | null;
  booksCount: number | null;
  primaryBooksCount: number | null;
  url: string | null;
}

export interface CatalogEdition {
  id: string;
  format: EditionFormat;
  formatLabel: string | null;
  isbn13: string | null;
  isbn10: string | null;
  asin: string | null;
  publisher: string | null;
  releaseYear: number | null;
  language: string | null;
  pages: number | null;
  audioSeconds: number | null;
  narrators: string[];
  imageUrl: string | null;
}

export interface OwnedView {
  bookIds: number[];
  formats: string[];
}

export interface MyWant {
  id: number;
  status: WantStatus;
  formats: WantFormats;
  note: string | null;
}

export interface BookView {
  book: CatalogBook;
  owned: OwnedView | null;
  want: MyWant | null;
  openRequests: number;
}

export interface Source {
  provider: string;
  fetchedAt: string;
  stale: boolean;
  problem: ProviderProblem | null;
}

export interface LinkView {
  catalogId: string | null;
  catalogName: string | null;
  chosenByUser: boolean;
  found: boolean;
}

export interface BookGroup {
  series: SeriesRef | null;
  books: BookView[];
}

export interface AuthorPage {
  author: CatalogAuthor | null;
  localAuthorId: number | null;
  groups: BookGroup[];
  collections: BookView[];
  /** Records nobody on Hardcover has shelved (translations, strays); shown folded. */
  rarelyRead: BookView[];
  ownedCount: number;
  bookCount: number;
  link: LinkView | null;
  source: Source | null;
  languages?: PageLanguages;
}

/** The language a page shows, books in other languages it hid, and the languages on offer (hl-67n.25). */
export interface PageLanguages {
  language: string;
  international: boolean;
  hidden: number;
  /** Language code → how many books come in it, most first. */
  available: Record<string, number>;
}

/** Overrides the user's saved choice for one request. */
export interface LanguageParams {
  language?: string;
  international?: boolean;
}

export interface SeriesEntry {
  position: number | null;
  book: BookView;
}

export interface SeriesPage {
  series: CatalogSeries | null;
  entries: SeriesEntry[];
  ownedNumbered: number;
  numbered: number;
  link: LinkView | null;
  source: Source | null;
  languages?: PageLanguages;
}

export interface BookPage {
  book: BookView;
  editions: CatalogEdition[];
  source: Source;
}

export interface AuthorHit {
  author: CatalogAuthor;
  localAuthorId: number | null;
}

export interface SearchPage {
  authors: AuthorHit[];
  series: CatalogSeries[];
  books: BookView[];
  source: Source;
}

export interface DiscoveryStatus {
  provider: string;
  configured: boolean;
  dailyRemaining: number | null;
  dailyResetAt: string | null;
}

/** Body of a 503 from discovery: the provider failed and nothing was cached. */
export interface DiscoveryProblem {
  reason: ProviderProblem;
  message: string;
  retryAfter: string | null;
}

export interface WantView {
  id: number;
  catalogId: string;
  title: string;
  authors: string[];
  seriesName: string | null;
  seriesPosition: number | null;
  imageUrl: string | null;
  releaseYear: number | null;
  formats: WantFormats;
  status: WantStatus;
  origin: 'MANUAL' | 'HARDCOVER';
  note: string | null;
  createdAt: string;
  decidedAt: string | null;
  arrivedAt?: string | null;
  owned: OwnedView | null;
}

export interface Requester {
  wantId: number;
  userId: number;
  name: string;
  formats: WantFormats;
  status: WantStatus;
  note: string | null;
  createdAt: string;
}

export interface RequestView {
  catalogId: string;
  title: string;
  authors: string[];
  seriesName: string | null;
  seriesPosition: number | null;
  imageUrl: string | null;
  releaseYear: number | null;
  status: WantStatus;
  requesters: Requester[];
  owned: OwnedView | null;
}

export interface ImportResult {
  onShelf: number;
  added: number;
  alreadyInLibrary: number;
  alreadyListed: number;
}

export type LocalCopy = 'COPY' | 'HARDLINK';

/** Admins' settings for user requests (hl-67n.44): late joiners, and how a book from another library reaches a requester. */
export interface RequestSettings {
  approveLateJoiners: boolean;
  ebookCopy: LocalCopy;
  audiobookCopy: LocalCopy;
}
