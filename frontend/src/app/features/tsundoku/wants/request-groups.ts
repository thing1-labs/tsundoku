import {OwnedView, RequestView} from '../discovery/discovery.models';
import {missingFormats, satisfies} from '../discovery/owned-formats';
import {AcquisitionStatus} from '../integrations/integration.service';

/** A request an admin can approve: still open, and not in the library in the format asked for. */
export function approvable(r: RequestView): boolean {
  return r.status === 'WANTED' && missingFormats(r).length > 0;
}

/** The reports that still matter: not those on a format the library has by now. */
export function pendingReports(reports: readonly AcquisitionStatus[] | undefined, owned: OwnedView | null): AcquisitionStatus[] {
  return (reports ?? []).filter(d => d.format === null || !satisfies(owned, d.format));
}

/** An approved request whose download failed and is still missing: what Retry is for (hl-67n.67). */
export function retryable(r: RequestView, downloads: Readonly<Record<string, AcquisitionStatus[]>>): boolean {
  return r.status === 'QUEUED' && pendingReports(downloads[r.catalogId], r.owned).some(d => d.state === 'FAILED') && missingFormats(r).length > 0;
}

export interface SeriesGroup {
  name: string;
  ids: string[];
}

/** Series with at least two of these requests (approvable ones, unless told otherwise), biggest first. */
export function seriesGroups(requests: readonly RequestView[], include: (r: RequestView) => boolean = approvable): SeriesGroup[] {
  const bySeries = new Map<string, string[]>();
  for (const r of requests) {
    if (r.seriesName && include(r)) bySeries.set(r.seriesName, [...(bySeries.get(r.seriesName) ?? []), r.catalogId]);
  }
  return [...bySeries].filter(([, ids]) => ids.length > 1).map(([name, ids]) => ({name, ids}))
    .sort((a, b) => b.ids.length - a.ids.length || a.name.localeCompare(b.name));
}
