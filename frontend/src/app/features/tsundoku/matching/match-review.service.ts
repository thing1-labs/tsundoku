import {HttpClient} from '@angular/common/http';
import {inject, Service} from '@angular/core';
import {lastValueFrom} from 'rxjs';

import {API_CONFIG} from '../../../core/config/api-config';

/** One book on the Review Matches page (hl-67n.22). */
export interface ReviewRow {
  bookId: number;
  title: string | null;
  authors: string[];
  hardcoverBookId: string | null;
  provider: string | null;
  theirTitle: string | null;
  reason: string | null;
  at: string | null;
}

export interface MatchReview {
  suspects: ReviewRow[];
  unmatched: ReviewRow[];
  rejected: ReviewRow[];
  suspectsCheckedAt: string | null;
  hardcoverConfigured: boolean;
}

export interface SuspectCheck {
  checked: number;
  suspects: number;
}

/** Tsundoku: the Review Matches API (admins). */
@Service()
export class MatchReviewService {
  private readonly http = inject(HttpClient);
  private readonly base = `${API_CONFIG.BASE_URL}/api/v1/tsundoku/match-review`;

  review(): Promise<MatchReview> {
    return lastValueFrom(this.http.get<MatchReview>(this.base));
  }

  checkSuspects(): Promise<SuspectCheck> {
    return lastValueFrom(this.http.post<SuspectCheck>(`${this.base}/check-suspects`, null));
  }
}

/** Rows whose title or authors contain every word typed (case-insensitive). */
export function filterRows(rows: readonly ReviewRow[], query: string): ReviewRow[] {
  const words = query.toLowerCase().split(/\s+/).filter(Boolean);
  if (words.length === 0) return [...rows];
  return rows.filter(r => {
    const text = [r.title ?? '', ...r.authors, r.theirTitle ?? ''].join(' ').toLowerCase();
    return words.every(w => text.includes(w));
  });
}
