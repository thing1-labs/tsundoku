import {Component, inject} from '@angular/core';
import {toSignal} from '@angular/core/rxjs-interop';
import {ActivatedRoute} from '@angular/router';
import {map} from 'rxjs';

import {SeriesCatalogComponent} from './series-catalog.component';

/** /discover/series/:catalogId — every book in a series, owned or not. */
@Component({
  selector: 'app-discover-series-page',
  imports: [SeriesCatalogComponent],
  template: `<div class="discover-sub-page"><app-series-catalog [catalogId]="catalogId()" [showHeader]="true" /></div>`,
  styles: [`:host { overflow-y: auto; } .discover-sub-page { padding: 1rem; max-width: 1100px; }`],
})
export class DiscoverSeriesPageComponent {
  private readonly route = inject(ActivatedRoute);
  readonly catalogId = toSignal(this.route.paramMap.pipe(map(p => p.get('catalogId'))), {initialValue: null});
}
