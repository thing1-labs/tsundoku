import {HttpClient} from '@angular/common/http';
import {inject, Service} from '@angular/core';
import {lastValueFrom} from 'rxjs';

import {API_CONFIG} from '../../../core/config/api-config';
import {DuplicateGroup, MergeAuthorsRequest} from './author-duplicates';

export interface MergeAuthorsResult {
  keptId: number;
  keptName: string;
  merged: number;
}

/** Tsundoku: duplicate authors (hl-67n.104). Admins only. */
@Service()
export class AuthorDuplicatesService {
  private readonly http = inject(HttpClient);
  private readonly url = `${API_CONFIG.BASE_URL}/api/v1/tsundoku/authors/duplicates`;

  suggestions(): Promise<DuplicateGroup[]> {
    return lastValueFrom(this.http.get<DuplicateGroup[]>(this.url));
  }

  merge(request: MergeAuthorsRequest): Promise<MergeAuthorsResult> {
    return lastValueFrom(this.http.post<MergeAuthorsResult>(`${this.url}/merge`, request));
  }

  dismiss(authorIds: number[]): Promise<void> {
    return lastValueFrom(this.http.post<void>(`${this.url}/dismiss`, {authorIds}));
  }
}
