import {TestBed} from '@angular/core/testing';
import {HttpClient, provideHttpClient, withInterceptors} from '@angular/common/http';
import {HttpTestingController, provideHttpClientTesting} from '@angular/common/http/testing';
import {afterEach, describe, expect, it} from 'vitest';
import {ReportLogService, reportInterceptor} from './report-log.service';

describe('ReportLogService (hl-67n.41)', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('notes a failed call without its query string, with the request id', () => {
    TestBed.configureTestingModule({providers: [provideHttpClient(withInterceptors([reportInterceptor])), provideHttpClientTesting()]});
    const http = TestBed.inject(HttpClient);
    const ctrl = TestBed.inject(HttpTestingController);
    http.get('http://host:6060/api/v1/media/book/2/cover?token=secret').subscribe({error: () => undefined});
    ctrl.expectOne(() => true).flush('no', {status: 500, statusText: 'x', headers: {'X-Request-Id': 'abc123'}});
    http.get('/api/v1/books').subscribe();
    ctrl.expectOne('/api/v1/books').flush([]);

    const entries = TestBed.inject(ReportLogService).snapshot();
    expect(entries.map(e => e.text)).toEqual(['GET /api/v1/media/book/2/cover -> 500 [abc123]']);
  });

  it('keeps only the newest entries', () => {
    const log = new ReportLogService();
    for (let i = 0; i < ReportLogService.MAX + 5; i++) {
      log.error(new Error(`e${i}`));
    }
    const entries = log.snapshot();
    expect(entries).toHaveLength(ReportLogService.MAX);
    expect(entries[0].text).toBe('error Error: e5');
  });
});
