import {TestBed} from '@angular/core/testing';
import {provideHttpClient} from '@angular/common/http';
import {HttpTestingController, provideHttpClientTesting} from '@angular/common/http/testing';
import {afterEach, describe, expect, it} from 'vitest';
import {SeriesSizeService} from './series-size.service';

describe('SeriesSizeService (hl-67n.37)', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('asks once per name and keeps the answers', () => {
    TestBed.configureTestingModule({providers: [provideHttpClient(), provideHttpClientTesting()]});
    const svc = TestBed.inject(SeriesSizeService);
    const http = TestBed.inject(HttpTestingController);

    svc.load(['Harry Potter', 'Cradle', 'Harry Potter']);
    const req = http.expectOne(r => r.url.endsWith('/api/v1/tsundoku/series-sizes'));
    expect(req.request.body).toEqual({names: ['Harry Potter', 'Cradle']});
    req.flush({'Harry Potter': 7});

    svc.load(['Harry Potter', 'Cradle']);
    http.expectNone(() => true);
    expect(svc.sizes()).toEqual({'Harry Potter': 7});
  });

  it('asks again after a failure', () => {
    TestBed.configureTestingModule({providers: [provideHttpClient(), provideHttpClientTesting()]});
    const svc = TestBed.inject(SeriesSizeService);
    const http = TestBed.inject(HttpTestingController);
    svc.load(['Cradle']);
    http.expectOne(() => true).flush('down', {status: 503, statusText: 'x'});
    svc.load(['Cradle']);
    http.expectOne(() => true).flush({});
  });
});
