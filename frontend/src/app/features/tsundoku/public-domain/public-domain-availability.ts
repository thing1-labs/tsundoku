import {HttpClient} from '@angular/common/http';
import {inject, Service, signal} from '@angular/core';
import {lastValueFrom} from 'rxjs';

import {API_CONFIG} from '../../../core/config/api-config';

/**
 * Whether Public Domain is offered: an integration for it is added and switched on. The menu shows the page only
 * then, and the page sends visitors to the dashboard otherwise (Jarod 12-10, hl-67n.106.1.12). Hidden until known.
 */
@Service()
export class PublicDomainAvailability {
  private readonly http = inject(HttpClient);
  private readonly state = signal(false);
  readonly available = this.state.asReadonly();

  /** Asks the server again; call it after an integration is added, switched on or off, or removed. */
  async refresh(): Promise<boolean> {
    try {
      const answer = await lastValueFrom(this.http.get<{available: boolean}>(
        `${API_CONFIG.BASE_URL}/api/v1/tsundoku/public-domain/available`));
      this.state.set(answer.available);
    } catch {
      this.state.set(false);
    }
    return this.state();
  }
}
