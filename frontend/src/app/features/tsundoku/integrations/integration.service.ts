import {HttpClient} from '@angular/common/http';
import {inject, Service} from '@angular/core';
import {lastValueFrom} from 'rxjs';

import {API_CONFIG} from '../../../core/config/api-config';

/** A tool allowed to read the acquisition queue (hl-67n.44). The token itself is never sent back after creation. */
export interface IntegrationView {
  id: number;
  name: string;
  tokenHint: string;
  createdAt: string;
  lastUsedAt: string | null;
  revokedAt: string | null;
}

export interface CreatedIntegration {
  integration: IntegrationView;
  token: string;
}

export type AcquisitionFormat = 'EBOOK' | 'AUDIOBOOK';
export type AcquisitionState = 'SEARCHING' | 'DOWNLOADING' | 'IMPORTED' | 'FAILED';

/** The latest report a tool made on a book, or on one format of it. Admins only: requesters see their request's status, not this. */
export interface AcquisitionStatus {
  format: AcquisitionFormat | null;
  state: AcquisitionState;
  progress: number | null;
  message: string | null;
  release: string | null;
  integration: string | null;
  updatedAt: string;
}

export interface AcquisitionEvent {
  format: AcquisitionFormat | null;
  state: AcquisitionState;
  progress: number | null;
  message: string | null;
  release: string | null;
  integration: string | null;
  at: string;
}

/** Tsundoku: the admin side of the integration API. */
@Service()
export class IntegrationService {
  private readonly http = inject(HttpClient);
  private readonly base = `${API_CONFIG.BASE_URL}/api/v1/tsundoku/integrations`;

  list(): Promise<IntegrationView[]> {
    return lastValueFrom(this.http.get<IntegrationView[]>(this.base));
  }

  create(name: string): Promise<CreatedIntegration> {
    return lastValueFrom(this.http.post<CreatedIntegration>(this.base, {name}));
  }

  revoke(id: number): Promise<void> {
    return lastValueFrom(this.http.delete<void>(`${this.base}/${id}`));
  }

  acquisitions(): Promise<Record<string, AcquisitionStatus[]>> {
    return lastValueFrom(this.http.get<Record<string, AcquisitionStatus[]>>(`${this.base}/acquisitions`));
  }

  /** Which tool put a file into BookDrop, by file name. */
  deliveries(): Promise<Record<string, string>> {
    return lastValueFrom(this.http.get<Record<string, string>>(`${this.base}/deliveries`));
  }

  retry(catalogId: string): Promise<void> {
    return lastValueFrom(this.http.post<void>(`${this.base}/acquisitions/${encodeURIComponent(catalogId)}/retry`, {}));
  }

  history(catalogId: string): Promise<AcquisitionEvent[]> {
    return lastValueFrom(this.http.get<AcquisitionEvent[]>(`${this.base}/acquisitions/${encodeURIComponent(catalogId)}/history`));
  }
}
