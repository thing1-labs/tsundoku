import {TestBed} from '@angular/core/testing';
import {provideHttpClient} from '@angular/common/http';
import {HttpTestingController, provideHttpClientTesting} from '@angular/common/http/testing';
import {afterEach, describe, expect, it} from 'vitest';

import {getTranslocoModule} from '../../../core/testing/transloco-testing';
import {ReportLogService} from './report-log.service';
import {ReportProblemComponent} from './report-problem.component';

describe('ReportProblemComponent (hl-67n.41)', () => {
  afterEach(() => TestBed.resetTestingModule());

  function create() {
    TestBed.configureTestingModule({
      imports: [ReportProblemComponent, getTranslocoModule()],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    TestBed.inject(ReportLogService).failedRequest('GET', '/api/v1/books/116?token=x', 500, 'aaa111');
    const fixture = TestBed.createComponent(ReportProblemComponent);
    fixture.detectChanges();
    const ctrl = TestBed.inject(HttpTestingController);
    return {fixture, c: fixture.componentInstance, ctrl};
  }

  it('shows the server details redacted and without titles unless asked', () => {
    const {c, ctrl} = create();
    ctrl.expectOne(r => r.url.endsWith('/api/v1/tsundoku/report/context')).flush({
      version: '2026.11.28.190', serverTime: '2026-11-28T23:00:00Z',
      requests: [{id: 'aaa111', at: '2026-11-28T22:59:00Z', method: 'GET', path: '/api/v1/books/116', status: 500, millis: 12,
        log: ["WARN MatchRefresh: ignoring result 'Believe Me' for reader@example.org"]}],
    });
    c.happened.set('Series page shows the wrong series');

    const text = c.reportText();
    expect(text).toContain('Series page shows the wrong series');
    expect(text).toContain('Version: 2026.11.28.190');
    expect(text).toContain('GET /api/v1/books/116 -> 500 [aaa111]');
    expect(text).toContain('ignoring result [title] for [email]');
    expect(text).not.toContain('token=');

    c.includeBookNames.set(true);
    expect(c.reportText()).toContain("'Believe Me'");
  });

  it('says so when the server cannot be asked', () => {
    const {c, ctrl} = create();
    ctrl.expectOne(() => true).flush('down', {status: 503, statusText: 'x'});
    expect(c.reportText()).toContain('(the server could not be asked)');
  });
});
