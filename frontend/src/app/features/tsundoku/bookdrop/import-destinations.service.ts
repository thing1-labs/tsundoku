import {HttpClient} from '@angular/common/http';
import {inject, Service} from '@angular/core';
import {lastValueFrom} from 'rxjs';

import {API_CONFIG} from '../../../core/config/api-config';
import {FileDestination} from './import-destinations';

export interface LibraryChoice {
  id: number;
  name: string;
}

export interface LibrarySettings {
  /** The main library: where files go unless a requester chose another. */
  main: number | null;
  /** The caller's library for their requests; null means the main library. */
  mine: number | null;
  /** The libraries the caller may choose. */
  choices: LibraryChoice[];
}

/** Tsundoku (hl-67n.101): default BookDrop destinations and the library choices behind them. */
@Service()
export class ImportDestinationsService {
  private readonly http = inject(HttpClient);
  private readonly url = `${API_CONFIG.BASE_URL}/api/v1/tsundoku`;

  /** By BookDrop file id. */
  async destinations(): Promise<Map<number, FileDestination>> {
    const list = await lastValueFrom(this.http.get<FileDestination[]>(`${this.url}/bookdrop/destinations`));
    return new Map(list.map(d => [d.fileId, d]));
  }

  settings(): Promise<LibrarySettings> {
    return lastValueFrom(this.http.get<LibrarySettings>(`${this.url}/libraries/settings`));
  }

  setMain(libraryId: number): Promise<void> {
    return lastValueFrom(this.http.put<void>(`${this.url}/libraries/main`, {libraryId}));
  }

  setMine(libraryId: number | null): Promise<void> {
    return lastValueFrom(this.http.put<void>(`${this.url}/libraries/mine`, {libraryId}));
  }
}
