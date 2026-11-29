import {ChangeDetectionStrategy, Component, inject, input, Input, output} from '@angular/core';
import {Button} from '@openng/optimus-ui/button';
import {Tooltip} from '@openng/optimus-ui/tooltip';
import {TranslocoPipe} from '@jsverse/transloco';
import {SeriesSummary} from '../../model/series.model';
import {BookNavigationService} from '../../../book/service/book-navigation.service';
import {UrlHelperService} from '../../../../shared/service/url-helper.service';
import {CoverComponent} from '../../../../shared/components/cover/cover.component';
import {seriesProgress, SeriesProgress} from '../../../tsundoku/series/series-progress';

@Component({
  selector: 'app-series-card',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './series-card.component.html',
  styleUrls: ['./series-card.component.scss'],
  imports: [Button, Tooltip, TranslocoPipe, CoverComponent]
})
export class SeriesCardComponent {
  protected urlHelper = inject(UrlHelperService);
  private readonly bookNavigation = inject(BookNavigationService);

  @Input({required: true}) series!: SeriesSummary;
  // TSUNDOKU: the bar shows owned of the whole series, with read inside it (hl-67n.37)
  readonly seriesSize = input<number | null>(null);
  readonly cardClick = output<SeriesSummary>();

  get progressPercent(): number {
    return Math.round(this.series.progress * 100);
  }

  // TSUNDOKU: hl-67n.37
  get owned(): SeriesProgress {
    return seriesProgress(this.series.books, this.seriesSize());
  }

  // TSUNDOKU: hl-67n.37
  percent(part: number, whole: number | null): number {
    return whole ? Math.min(100, Math.round((part / whole) * 100)) : 0;
  }

  get authorsDisplay(): string {
    if (!this.series.authors.length) return '';
    if (this.series.authors.length <= 2) return this.series.authors.join(', ');
    return this.series.authors.slice(0, 2).join(', ') + ' +' + (this.series.authors.length - 2);
  }

  getCoverUrl(index: number): string | null {
    const book = this.series.coverBooks[index];
    if (!book) return null;
    const isAudiobook = book.primaryFile?.bookType === 'AUDIOBOOK';
    return isAudiobook
      ? this.urlHelper.getAudiobookThumbnailUrl(book.id, book.metadata?.audiobookCoverUpdatedOn)
      : this.urlHelper.getThumbnailUrl(book.id, book.metadata?.coverUpdatedOn);
  }

  onCardClick(event: Event): void {
    event.stopPropagation();
    this.cardClick.emit(this.series);
  }

  readNext(event: MouseEvent): void {
    event.stopPropagation();
    if (this.series.nextUnread) {
      this.bookNavigation.readBook(this.series.nextUnread);
    }
  }
}
