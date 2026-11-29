import {HttpClient, HttpErrorResponse, HttpParams} from '@angular/common/http';
import {inject, Service} from '@angular/core';
import {lastValueFrom} from 'rxjs';

import {API_CONFIG} from '../../../core/config/api-config';
import {
  AuthorPage, BookPage, CatalogAuthor, DiscoveryProblem, DiscoveryStatus, ImportResult, ProviderProblem, RequestView,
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

  author(catalogId: string): Promise<AuthorPage> {
    return lastValueFrom(this.http.get<AuthorPage>(`${this.discover}/authors/${encodeURIComponent(catalogId)}`));
  }

  libraryAuthor(authorId: number): Promise<AuthorPage> {
    return lastValueFrom(this.http.get<AuthorPage>(`${this.discover}/library-authors/${authorId}`));
  }

  authorCandidates(authorId: number): Promise<CatalogAuthor[]> {
    return lastValueFrom(this.http.get<CatalogAuthor[]>(`${this.discover}/library-authors/${authorId}/candidates`));
  }

  linkAuthor(authorId: number, author: CatalogAuthor): Promise<AuthorPage> {
    return lastValueFrom(this.http.put<AuthorPage>(`${this.discover}/library-authors/${authorId}/link`,
      {catalogId: author.id, catalogName: author.name}));
  }

  series(catalogId: string): Promise<SeriesPage> {
    return lastValueFrom(this.http.get<SeriesPage>(`${this.discover}/series/${encodeURIComponent(catalogId)}`));
  }

  librarySeries(name: string): Promise<SeriesPage> {
    return lastValueFrom(this.http.get<SeriesPage>(`${this.discover}/library-series`, {params: new HttpParams().set('name', name)}));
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
