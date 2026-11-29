import {HttpClient} from '@angular/common/http';
import {inject, Service} from '@angular/core';
import {lastValueFrom} from 'rxjs';

import {API_CONFIG} from '../../../core/config/api-config';

export type ProviderStop = 'NOT_CONFIGURED' | 'KEY_REJECTED' | 'QUOTA_EXHAUSTED' | 'RATE_LIMITED' | 'UNAVAILABLE';

export interface AuthorInfoProgress {
  running: boolean;
  trigger: 'MANUAL' | 'AUTOMATIC' | null;
  total: number;
  done: number;
  updated: number;
  notFound: number;
  failed: number;
  hardcoverStopped: ProviderStop | null;
  startedAt: string | null;
  finishedAt: string | null;
}

export interface AuthorInfoStatus {
  progress: AuthorInfoProgress;
  /** Authors still missing a bio or photo (or, during a run, still to do). */
  missing: number;
}

/** Tsundoku: bulk author bio/photo fetch (Hardcover, then Audible). */
@Service()
export class AuthorInfoService {
  private readonly http = inject(HttpClient);
  private readonly url = `${API_CONFIG.BASE_URL}/api/v1/tsundoku/authors/fetch-missing`;

  status(): Promise<AuthorInfoStatus> {
    return lastValueFrom(this.http.get<AuthorInfoStatus>(this.url));
  }

  start(): Promise<AuthorInfoStatus> {
    return lastValueFrom(this.http.post<AuthorInfoStatus>(this.url, null));
  }
}
