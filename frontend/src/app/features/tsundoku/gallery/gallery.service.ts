import {HttpClient} from '@angular/common/http';
import {inject, Service} from '@angular/core';
import {lastValueFrom} from 'rxjs';

import {API_CONFIG} from '../../../core/config/api-config';
import {PublicDomainAvailability} from '../public-domain/public-domain-availability';

/** hl-67n.105: the integrations gallery. Mirrors GalleryDtos and GalleryManifest on the server. */
export type SettingType = 'bool' | 'int' | 'string' | 'enum' | 'secret' | 'path' | 'library';
export type SettingValue = string | number | boolean | null;

export interface SettingSpec {
  key: string;
  type: SettingType;
  label: string;
  help: string | null;
  default: SettingValue;
  optional: boolean | null;
  min: number | null;
  max: number | null;
  options: string[] | null;
}

export interface SourceSpec {
  id: string;
  name: string;
  protocol: string;
  url: string;
  enabledByDefault: boolean | null;
  placeholder: boolean | null;
  note: string | null;
  /** Built but not seen working end to end; shown as such. */
  beta: boolean | null;
}

export interface Manifest {
  id: string;
  name: string;
  version: string;
  kind: 'source' | 'service';
  publisher: string | null;
  description: string | null;
  homepage: string | null;
  contacts: string[] | null;
  scopes: string[] | null;
  library: {defaultName: string; formats: string[]} | null;
  settings: SettingSpec[] | null;
  sources: SourceSpec[] | null;
  service: {image: string; memoryMb: number | null; imageMb: number | null; compose: string | null} | null;
}

export interface Available {
  id: string;
  name: string;
  version: string;
  kind: 'source' | 'service';
  publisher: string | null;
  summary: string | null;
  origin: 'BUNDLED' | 'OFFICIAL_LIST';
  installedVersion: string | null;
  updateAvailable: boolean;
  /** hl-67n.105.11: a source integration this Tsundoku has no code for yet. */
  comingSoon: boolean;
}

export interface Installed {
  id: number;
  manifestId: string;
  name: string;
  version: string;
  kind: 'source' | 'service';
  official: boolean;
  enabled: boolean;
  tokenHint: string | null;
  lastCheckIn: string | null;
  installedAt: string;
  comingSoon: boolean;
}

export interface Gallery {
  allowUnofficial: boolean;
  refreshedAt: string | null;
  refreshedFrom: string | null;
  available: Available[];
  installed: Installed[];
}

export interface Preview {
  manifest: Manifest;
  sha256: string;
  official: boolean;
  installedVersion: string | null;
  changes: string[];
}

export interface Detail {
  integration: Installed;
  manifest: Manifest;
  values: Record<string, SettingValue>;
  secretsSet: Record<string, boolean>;
  sources: Record<string, boolean>;
  compose: string | null;
}

export interface Added {
  detail: Detail;
  token: string | null;
  composeWithToken: string | null;
}

export interface SettingsUpdate {
  values?: Record<string, SettingValue>;
  /** Absent: keep. "": clear. */
  secrets?: Record<string, string>;
  sources?: Record<string, boolean>;
}

@Service()
export class GalleryService {
  private readonly http = inject(HttpClient);
  private readonly publicDomain = inject(PublicDomainAvailability);
  private readonly url = `${API_CONFIG.BASE_URL}/api/v1/tsundoku/gallery`;

  gallery(): Promise<Gallery> {
    return lastValueFrom(this.http.get<Gallery>(this.url));
  }

  refresh(): Promise<Gallery> {
    return lastValueFrom(this.http.post<Gallery>(`${this.url}/refresh`, {}));
  }

  allowUnofficial(allow: boolean): Promise<Gallery> {
    return lastValueFrom(this.http.put<Gallery>(`${this.url}/allow-unofficial`, {allow}));
  }

  preview(manifestId: string): Promise<Preview> {
    return lastValueFrom(this.http.get<Preview>(`${this.url}/available/${encodeURIComponent(manifestId)}`));
  }

  add(manifestId: string): Promise<Added> {
    return this.changed(lastValueFrom(this.http.post<Added>(`${this.url}/available/${encodeURIComponent(manifestId)}/add`, {})));
  }

  previewFile(manifest: string): Promise<Preview> {
    return lastValueFrom(this.http.post<Preview>(`${this.url}/file/preview`, manifest, {headers: {'Content-Type': 'application/json'}}));
  }

  addFile(manifest: string): Promise<Added> {
    return lastValueFrom(this.http.post<Added>(`${this.url}/file/add`, manifest, {headers: {'Content-Type': 'application/json'}}));
  }

  detail(id: number): Promise<Detail> {
    return lastValueFrom(this.http.get<Detail>(`${this.url}/installed/${id}`));
  }

  save(id: number, update: SettingsUpdate): Promise<Detail> {
    return lastValueFrom(this.http.put<Detail>(`${this.url}/installed/${id}/settings`, update));
  }

  setEnabled(id: number, enabled: boolean): Promise<Detail> {
    return this.changed(lastValueFrom(this.http.put<Detail>(`${this.url}/installed/${id}/enabled`, {enabled})));
  }

  update(id: number): Promise<Detail> {
    return lastValueFrom(this.http.post<Detail>(`${this.url}/installed/${id}/update`, {}));
  }

  newToken(id: number): Promise<Added> {
    return lastValueFrom(this.http.post<Added>(`${this.url}/installed/${id}/token`, {}));
  }

  remove(id: number): Promise<void> {
    return this.changed(lastValueFrom(this.http.delete<void>(`${this.url}/installed/${id}`)));
  }

  /** TSUNDOKU hl-67n.106.1.12: the menu shows Public Domain only while it is offered, so ask again after a change. */
  private async changed<T>(done: Promise<T>): Promise<T> {
    const result = await done;
    void this.publicDomain.refresh();
    return result;
  }
}
