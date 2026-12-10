import {Component, computed, inject, input, output, signal} from '@angular/core';
import {TranslocoDirective} from '@jsverse/transloco';
import {Button} from '@openng/optimus-ui/button';

import {injectBookActionFeedback} from '../../book/service/book-action-feedback';
import {SeriesPage, WantFormats} from './discovery.models';
import {DiscoveryService} from './discovery.service';
import {satisfies} from './owned-formats';
import {isAnnounced} from './announced';

/** Asks for every missing main book of a series at once, in any format, one, or both (hl-67n.54). */
@Component({
  selector: 'app-series-want-all',
  imports: [TranslocoDirective, Button],
  template: `
    <ng-container *transloco="let t; prefix: 'tsundoku.discover.series'">
      @if (offers().length) {
        <div class="want-all">
          @for (o of offers(); track o.formats) {
            <p-button size="small" icon="pi pi-heart" [outlined]="o.formats === 'ANY'" [text]="o.formats !== 'ANY'"
                      [label]="t('wantAll.' + o.formats, {count: o.ids.length})" [disabled]="wanting()"
                      (onClick)="wantAll(o.formats)" />
          }
        </div>
      }
    </ng-container>
  `,
  styles: [`.want-all { display: flex; flex-wrap: wrap; gap: 0.5rem; }`],
})
export class SeriesWantAllComponent {
  private readonly discovery = inject(DiscoveryService);
  private readonly feedback = injectBookActionFeedback();

  readonly page = input.required<SeriesPage>();
  readonly changed = output<SeriesPage>();
  readonly wanting = signal(false);

  readonly offers = computed(() => {
    const all: WantFormats[] = ['ANY', 'BOTH', 'EBOOK', 'AUDIOBOOK'];
    return all.map(formats => ({formats, ids: this.wantable(formats)})).filter(o => o.ids.length > 0);
  });

  /** The main (whole-numbered) books that lack this format and are not asked for yet; announced ones wait until they are out (hl-67n.111). */
  wantable(formats: WantFormats): string[] {
    const ebook = formats === 'EBOOK' || formats === 'BOTH';
    const audio = formats === 'AUDIOBOOK' || formats === 'BOTH';
    return this.page().entries
      .filter(e => e.position != null && Number.isInteger(e.position) && !isAnnounced(e.book.book))
      .filter(({book: v}) => (!v.want || v.want.status === 'LISTED') && !satisfies(v.owned, formats)
        && !(ebook && v.book.hasEbook === false) && !(audio && v.book.hasAudiobook === false))
      .map(e => e.book.book.id);
  }

  async wantAll(formats: WantFormats): Promise<void> {
    const page = this.page();
    const ids = this.wantable(formats);
    if (!page.series || !ids.length || this.wanting()) return;
    this.wanting.set(true);
    try {
      const added = await this.discovery.wantSeries(page.series.id, ids, formats);
      const byId = new Map(added.map(w => [w.catalogId, w]));
      this.changed.emit({...page, entries: page.entries.map(e => {
        const w = byId.get(e.book.book.id);
        return w ? {...e, book: {...e.book, want: {id: w.id, status: w.status, formats: w.formats, note: w.note}}} : e;
      })});
      this.feedback.show('success', 'tsundoku.wants.toast.seriesWanted', {count: added.length, series: page.series.name});
    } catch (error) {
      this.feedback.error('tsundoku.wants.toast.failed', error);
    } finally {
      this.wanting.set(false);
    }
  }
}
