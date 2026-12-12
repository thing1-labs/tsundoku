import {HttpClient} from '@angular/common/http';
import {inject, Service} from '@angular/core';
import {lastValueFrom} from 'rxjs';

import {API_CONFIG} from '../../../core/config/api-config';

/** Whether Tsundoku asks GitHub for its newest release (hl-67n.119). Admins only. */
@Service()
export class UpdateCheckService {
  private readonly http = inject(HttpClient);
  private readonly url = `${API_CONFIG.BASE_URL}/api/v1/tsundoku/update-check`;

  async enabled(): Promise<boolean> {
    return (await lastValueFrom(this.http.get<{enabled: boolean}>(this.url))).enabled;
  }

  async setEnabled(enabled: boolean): Promise<boolean> {
    return (await lastValueFrom(this.http.put<{enabled: boolean}>(this.url, {enabled}))).enabled;
  }
}
