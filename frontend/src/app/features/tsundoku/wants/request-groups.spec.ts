import {describe, expect, it} from 'vitest';

import {RequestView, WantStatus} from '../discovery/discovery.models';
import {AcquisitionStatus} from '../integrations/integration.service';
import {approvable, pendingReports, retryable, seriesGroups} from './request-groups';

function request(catalogId: string, seriesName: string | null, status: WantStatus = 'WANTED', owned: string[] | null = null): RequestView {
  return {
    catalogId, seriesName, status, owned: owned && {bookIds: [1], formats: owned},
    requesters: [{formats: 'AUDIOBOOK', status}],
  } as unknown as RequestView;
}

describe('approvable', () => {
  it('is open and missing in the format asked for', () => {
    expect(approvable(request('a', null))).toBe(true);
    expect(approvable(request('a', null, 'WANTED', ['EBOOK']))).toBe(true);
    expect(approvable(request('a', null, 'WANTED', ['AUDIOBOOK']))).toBe(false);
    expect(approvable(request('a', null, 'QUEUED'))).toBe(false);
  });
});

describe('seriesGroups', () => {
  it('offers series with several approvable requests, biggest first', () => {
    const groups = seriesGroups([
      request('a1', 'Cradle'), request('a2', 'Cradle'), request('a3', 'Cradle', 'QUEUED'),
      request('b1', 'Dune'), request('b2', 'Dune'), request('b3', 'Dune'),
      request('c1', 'Alone'), request('d1', null), request('d2', null),
    ]);
    expect(groups).toEqual([{name: 'Dune', ids: ['b1', 'b2', 'b3']}, {name: 'Cradle', ids: ['a1', 'a2']}]);
  });
});

describe('pendingReports', () => {
  const ebook = {state: 'IMPORTED', format: 'EBOOK'} as AcquisitionStatus;
  const audio = {state: 'FAILED', format: 'AUDIOBOOK'} as AcquisitionStatus;

  it('keeps each format until the library has it', () => {
    expect(pendingReports([ebook, audio], null)).toEqual([ebook, audio]);
    expect(pendingReports([ebook, audio], {bookIds: [1], formats: ['EBOOK']})).toEqual([audio]);
    expect(pendingReports(undefined, null)).toEqual([]);
  });

  it('lets a failed format be retried although the other one worked', () => {
    expect(retryable(request('a', null, 'QUEUED'), {a: [ebook, audio]})).toBe(true);
    expect(retryable(request('a', null, 'QUEUED'), {a: [ebook]})).toBe(false);
  });
});

describe('retryable', () => {
  const failed = [{state: 'FAILED', format: null} as AcquisitionStatus];
  const downloads = {a: failed, b: failed, c: [{state: 'DOWNLOADING', format: null} as AcquisitionStatus], d: failed};

  it('is approved, failed and still missing', () => {
    expect(retryable(request('a', null, 'QUEUED'), downloads)).toBe(true);
    expect(retryable(request('b', null, 'QUEUED', ['AUDIOBOOK']), downloads)).toBe(false);
    expect(retryable(request('c', null, 'QUEUED'), downloads)).toBe(false);
    expect(retryable(request('d', null, 'DECLINED'), downloads)).toBe(false);
    expect(retryable(request('e', null, 'QUEUED'), downloads)).toBe(false);
  });

  it('groups by series', () => {
    const list = [request('a', 'Dune', 'QUEUED'), request('b', 'Dune', 'QUEUED'), request('c', 'Dune', 'QUEUED')];
    expect(seriesGroups(list, r => retryable(r, downloads))).toEqual([{name: 'Dune', ids: ['a', 'b']}]);
  });
});
