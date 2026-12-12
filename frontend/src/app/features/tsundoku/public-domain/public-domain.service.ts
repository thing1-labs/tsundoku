import {HttpClient, HttpParams} from '@angular/common/http';
import {inject, Service} from '@angular/core';
import {lastValueFrom} from 'rxjs';

import {API_CONFIG} from '../../../core/config/api-config';

/** hl-67n.105.4: public domain ebooks. Mirrors PublicDomainService's records on the server. */
export type PdState = 'QUEUED' | 'DOWNLOADING' | 'DONE' | 'FAILED' | 'CANCELLED';

export interface PdTitle {
  source: string;
  id: string;
  title: string;
  authors: string;
  language: string;
  subjects: string;
  issued: string | null;
  state: PdState | null;
}

export interface PdCatalog {
  source: string;
  fetchedAt: string | null;
  titles: number;
  lastError: string | null;
  refreshing: boolean;
}

export interface PdPage {
  /** The source these titles come from; null when nothing can be searched. */
  source: string | null;
  /** The switched-on sources, in the order to offer them. */
  sources: string[];
  titles: PdTitle[];
  more: boolean;
  catalog: PdCatalog | null;
  /** notAdded: no admin has added the integration; noSources: every source is switched off; sourceDown: the
   * source did not answer (Wikisource and Standard Ebooks are searched live); loginRefused: Standard Ebooks did not
   * accept the Patrons Circle e-mail. */
  unavailable: 'notAdded' | 'noSources' | 'sourceDown' | 'loginRefused' | null;
  /** The books can be opened at the source but not added here (Standard Ebooks without a Patrons Circle e-mail). */
  linkOnly: boolean;
}

export interface PdDownload {
  id: number;
  source: string;
  sourceId: string;
  title: string;
  authors: string;
  state: PdState;
  message: string | null;
  createdAt: string;
  updatedAt: string;
}

@Service()
export class PublicDomainService {
  private readonly http = inject(HttpClient);
  private readonly url = `${API_CONFIG.BASE_URL}/api/v1/tsundoku/public-domain`;

  titles(source: string, q: string, language: string, page: number): Promise<PdPage> {
    let params = new HttpParams().set('page', page).set('source', source);
    if (q.trim()) params = params.set('q', q.trim());
    if (language) params = params.set('language', language);
    return lastValueFrom(this.http.get<PdPage>(`${this.url}/titles`, {params}));
  }

  add(t: PdTitle): Promise<PdDownload> {
    return lastValueFrom(this.http.post<PdDownload>(
      `${this.url}/titles/${encodeURIComponent(t.source)}/${encodeURIComponent(t.id)}/add`, {}));
  }

  downloads(): Promise<PdDownload[]> {
    return lastValueFrom(this.http.get<PdDownload[]>(`${this.url}/downloads`));
  }
}
