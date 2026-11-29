import {HttpClient} from '@angular/common/http';
import {inject, Service, signal} from '@angular/core';

import {API_CONFIG} from '../../../core/config/api-config';

/**
 * Tsundoku hl-67n.37: how many books each series has, from the catalogue cache (no provider
 * calls). Asked once per set of series names and kept for the session.
 */
@Service()
export class SeriesSizeService {
  private readonly http = inject(HttpClient);
  readonly sizes = signal<Readonly<Record<string, number>>>({});
  private readonly asked = new Set<string>();

  load(names: readonly string[]): void {
    const fresh = [...new Set(names)].filter(n => n && !this.asked.has(n));
    if (!fresh.length) {
      return;
    }
    fresh.forEach(n => this.asked.add(n));
    this.http.post<Record<string, number>>(`${API_CONFIG.BASE_URL}/api/v1/tsundoku/series-sizes`, {names: fresh}).subscribe({
      next: found => this.sizes.update(s => ({...s, ...found})),
      // without sizes the cards still show what you own; ask again next time
      error: () => fresh.forEach(n => this.asked.delete(n)),
    });
  }
}
