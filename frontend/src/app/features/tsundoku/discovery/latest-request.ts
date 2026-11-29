/**
 * Lets a page drop answers to requests it no longer cares about (hl-67n.24).
 *
 * Opening a second author while the first is still loading starts a second request; without
 * this, whichever answer arrives last wins, and that can be the first author's.
 *
 *   const current = this.latest.begin();
 *   const page = await load();
 *   if (current()) this.page.set(page);
 */
export class LatestRequest {
  private seq = 0;

  /** Starts a request; the returned check is true while no later one has started. */
  begin(): () => boolean {
    const mine = ++this.seq;
    return () => mine === this.seq;
  }
}
