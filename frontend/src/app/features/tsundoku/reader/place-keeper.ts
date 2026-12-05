import {signal} from '@angular/core';

export interface Place {
  cfi: string;
  fraction: number;
}

/** Pages read after a jump until the way back is taken away. */
const TURNS = 5;

/**
 * Tsundoku: a jump (search, contents, slider, link) does not move the reader's place until they read on, and there
 * is a way back (hl-67n.78).
 */
export class PlaceKeeper {
  private readonly _back = signal<Place | null>(null);
  readonly back = this._back.asReadonly();

  /** The saved place stays where it was. */
  holding = false;

  private landing: string | null = null;
  private turns = 0;
  private returning = false;

  /** Every new position; the reason is foliate's: turning a page or scrolling, or going somewhere. */
  located(reason: string | null | undefined, cfi: string | null | undefined): void {
    if (!cfi) return;
    const reading = reason === 'page' || reason === 'snap' || reason === 'scroll' || reason === null;
    // a tap reports 'snap' without having moved
    if (reading && cfi !== this.landing) {
      this.returning = false;
      if (this.holding) {
        this.holding = false;
        this.turns = 1;
      } else if (this._back() && ++this.turns >= TURNS) {
        this._back.set(null);
      }
    }
    this.landing = cfi;
  }

  /** The view went somewhere; `from` is where the reader was, if they were anywhere yet. */
  jumped(from: Place | null): void {
    if (this.returning) {
      this.returning = false;
      return;
    }
    if (!from || this.holding || from.cfi === this.landing) return;
    this._back.set(from);
    this.holding = true;
  }

  /** The way back; null when there is none. */
  take(): string | null {
    const place = this._back();
    if (!place) return null;
    this._back.set(null);
    this.holding = false;
    this.returning = true;
    return place.cfi;
  }

  /** Stay here: this is the place now. */
  stay(): void {
    this._back.set(null);
    this.holding = false;
  }
}
