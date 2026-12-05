import {Component, inject} from '@angular/core';
import {toSignal} from '@angular/core/rxjs-interop';
import {ActivatedRoute} from '@angular/router';
import {map} from 'rxjs';

import {AuthorCatalogComponent} from './author-catalog.component';

/** /discover/author/:catalogId — an author we may not have any books by. */
@Component({
  selector: 'app-discover-author-page',
  imports: [AuthorCatalogComponent],
  template: `<div class="discover-sub-page"><app-author-catalog [catalogId]="catalogId()" [showHeader]="true" /></div>`,
  styles: [`:host { overflow-y: auto; } .discover-sub-page { padding: 1rem; max-width: 1100px; }`],
})
export class DiscoverAuthorPageComponent {
  private readonly route = inject(ActivatedRoute);
  readonly catalogId = toSignal(this.route.paramMap.pipe(map(p => p.get('catalogId'))), {initialValue: null});
}
