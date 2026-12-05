import {HttpClient, HttpErrorResponse, HttpParams} from '@angular/common/http';
import {inject, Service} from '@angular/core';
import {lastValueFrom} from 'rxjs';

import {API_CONFIG} from '../../../core/config/api-config';
import {
  AuthorPage, BookPage, CatalogAuthor, CatalogSeries, DiscoveryProblem, DiscoveryStatus, ImportResult, LanguageParams, ProviderProblem, RequestSettings,
  RequestView,
  SearchPage, SeriesPage, WantFormats, WantView,
} from './discovery.models';

const PROVIDER_PROBLEMS: readonly ProviderProblem[] = ['NOT_CONFIGURED', 'KEY_REJECTED', 'QUOTA_EXHAUSTED', 'RATE_LIMITED', 'USER_LIMIT', 'UNAVAILABLE'];

/** Tsundoku F2/F3 API: catalogue pages and the wishlist. */
@Service()
export class DiscoveryService {
  private readonly http = inject(HttpClient);
  private readonly discover = `${API_CONFIG.BASE_URL}/api/v1/tsundoku/discover`;
  private readonly wants = `${API_CONFIG.BASE_URL}/api/v1/tsundoku/wants`;

  status(): Promise<DiscoveryStatus> {
    return lastValueFrom(this.http.get<DiscoveryStatus>(`${this.discover}/status`));
  }

  search(q: string): Promise<SearchPage> {
    return lastValueFrom(this.http.get<SearchPage>(`${this.discover}/search`, {params: new HttpParams().set('q', q)}));
  }

  author(catalogId: string, lang?: LanguageParams): Promise<AuthorPage> {
    return lastValueFrom(this.http.get<AuthorPage>(`${this.discover}/authors/${encodeURIComponent(catalogId)}`,
      {params: languageParams(lang)}));
  }

  libraryAuthor(authorId: number, lang?: LanguageParams): Promise<AuthorPage> {
    return lastValueFrom(this.http.get<AuthorPage>(`${this.discover}/library-authors/${authorId}`, {params: languageParams(lang)}));
  }

  authorCandidates(authorId: number): Promise<CatalogAuthor[]> {
    return lastValueFrom(this.http.get<CatalogAuthor[]>(`${this.discover}/library-authors/${authorId}/candidates`));
  }

  linkAuthor(authorId: number, author: CatalogAuthor): Promise<AuthorPage> {
    return lastValueFrom(this.http.put<AuthorPage>(`${this.discover}/library-authors/${authorId}/link`,
      {catalogId: author.id, catalogName: author.name}));
  }

  series(catalogId: string, lang?: LanguageParams): Promise<SeriesPage> {
    return lastValueFrom(this.http.get<SeriesPage>(`${this.discover}/series/${encodeURIComponent(catalogId)}`,
      {params: languageParams(lang)}));
  }

  librarySeries(name: string, lang?: LanguageParams): Promise<SeriesPage> {
    return lastValueFrom(this.http.get<SeriesPage>(`${this.discover}/library-series`,
      {params: languageParams(lang).set('name', name)}));
  }

  seriesCandidates(name: string): Promise<CatalogSeries[]> {
    return lastValueFrom(this.http.get<CatalogSeries[]>(`${this.discover}/library-series/candidates`,
      {params: new HttpParams().set('name', name)}));
  }

  linkSeries(name: string, series: CatalogSeries): Promise<SeriesPage> {
    return lastValueFrom(this.http.put<SeriesPage>(`${this.discover}/library-series/link`,
      {catalogId: series.id, catalogName: series.name}, {params: new HttpParams().set('name', name)}));
  }

  /** Clears a library series from its books and locks the field (hl-67n.60). */
  notASeries(name: string): Promise<{cleared: number}> {
    return lastValueFrom(this.http.put<{cleared: number}>(`${this.discover}/library-series/not-a-series`, null,
      {params: new HttpParams().set('name', name)}));
  }

  book(catalogId: string): Promise<BookPage> {
    return lastValueFrom(this.http.get<BookPage>(`${this.discover}/books/${encodeURIComponent(catalogId)}`));
  }

  // ---- wishlist ----

  myWants(): Promise<WantView[]> {
    return lastValueFrom(this.http.get<WantView[]>(this.wants));
  }

  want(catalogId: string, formats: WantFormats): Promise<WantView> {
    return lastValueFrom(this.http.post<WantView>(this.wants, {catalogId, formats}));
  }

  wantSeries(seriesId: string, catalogIds: string[], formats: WantFormats): Promise<WantView[]> {
    return lastValueFrom(this.http.post<WantView[]>(`${this.wants}/series`, {seriesId, catalogIds, formats}));
  }

  removeWant(wantId: number): Promise<void> {
    return lastValueFrom(this.http.delete<void>(`${this.wants}/${wantId}`));
  }

  /** Admins only. */
  get(catalogId: string, formats: WantFormats): Promise<WantView> {
    return lastValueFrom(this.http.post<WantView>(`${this.wants}/get`, {catalogId, formats}));
  }

  /** Admins only. */
  requests(): Promise<RequestView[]> {
    return lastValueFrom(this.http.get<RequestView[]>(`${this.wants}/requests`));
  }

  requestSettings(): Promise<RequestSettings> {
    return lastValueFrom(this.http.get<RequestSettings>(`${this.wants}/settings`));
  }

  saveRequestSettings(settings: RequestSettings): Promise<RequestSettings> {
    return lastValueFrom(this.http.put<RequestSettings>(`${this.wants}/settings`, settings));
  }

  /** Admins only. */
  approve(catalogIds: string[]): Promise<{approved: number}> {
    return lastValueFrom(this.http.post<{approved: number}>(`${this.wants}/approve`, {catalogIds}));
  }

  /** Admins only. */
  decline(catalogId: string, note: string | null): Promise<{declined: number}> {
    return lastValueFrom(this.http.post<{declined: number}>(`${this.wants}/decline`, {catalogId, note}));
  }

  importHardcover(): Promise<ImportResult> {
    return lastValueFrom(this.http.post<ImportResult>(`${this.wants}/import/hardcover`, {}));
  }
}

/** The provider problem behind a failed discovery call, if it was one. */
export function discoveryProblem(error: unknown): DiscoveryProblem | null {
  if (!(error instanceof HttpErrorResponse) || error.status !== 503) return null;
  const body: unknown = error.error;
  if (typeof body !== 'object' || body === null || !('reason' in body)) return null;
  const reason = PROVIDER_PROBLEMS.find(r => r === body.reason);
  if (!reason) return null;
  const message = 'message' in body && typeof body.message === 'string' ? body.message : '';
  const retryAfter = 'retryAfter' in body && typeof body.retryAfter === 'string' ? body.retryAfter : null;
  return {reason, message, retryAfter};
}

/** Tsundoku (hl-67n.25): a page's language choice as query parameters; none means the user's saved choice. */
function languageParams(lang?: LanguageParams): HttpParams {
  let params = new HttpParams();
  if (lang?.language) params = params.set('language', lang.language);
  if (lang?.international != null) params = params.set('international', String(lang.international));
  return params;
}
