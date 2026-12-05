import {ChangeDetectionStrategy, Component, input, output} from '@angular/core';
import {FormsModule} from '@angular/forms';
import {TranslocoPipe} from '@jsverse/transloco';
import {Rating, RatingRateEvent} from '@openng/optimus-ui/rating';

/** Tsundoku (hl-67n.86): a small card at the story's end, with the reader's own rating. */
@Component({
  selector: 'app-finished-card',
  imports: [FormsModule, Rating, TranslocoPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="finished-card" role="status">
      <span class="title">{{ 'readerEbook.reader.finished' | transloco }}</span>
      <span role="group" [attr.aria-label]="'readerEbook.reader.yourRating' | transloco">
        <p-rating [ngModel]="rating()" (onRate)="onRate($event)" stars="10" />
      </span>
      <button type="button" class="close" (click)="closed.emit()"
              [attr.aria-label]="'readerEbook.reader.closeFinished' | transloco">&#10005;</button>
    </div>
  `,
  styleUrl: './finished-card.component.scss',
})
export class FinishedCardComponent {
  readonly rating = input<number | null | undefined>(null);
  readonly rated = output<number>();
  readonly closed = output<void>();

  onRate(event: RatingRateEvent): void {
    this.rated.emit(event.value);
  }
}
