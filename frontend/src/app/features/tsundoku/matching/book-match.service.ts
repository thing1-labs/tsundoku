import {HttpClient} from '@angular/common/http';
import {inject, Service} from '@angular/core';
import {lastValueFrom} from 'rxjs';

import {API_CONFIG} from '../../../core/config/api-config';

export interface MatchResult {
  bookId: number;
  hardcoverBookId: string;
  hardcoverSlug: string | null;
  title: string | null;
  cleared: string[];
  /** ISBNs from another book, swapped for the picked book's own (never left empty). */
  replaced: string[];
}

/** Tsundoku: Fix Match API. */
@Service()
export class BookMatchService {
  private readonly http = inject(HttpClient);
  private readonly base = `${API_CONFIG.BASE_URL}/api/v1/tsundoku/books`;

  match(bookId: number, catalogId: string): Promise<MatchResult> {
    return lastValueFrom(this.http.put<MatchResult>(`${this.base}/${bookId}/match`, {catalogId}));
  }
}
