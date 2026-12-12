import {provideHttpClient} from '@angular/common/http';
import {HttpTestingController, provideHttpClientTesting} from '@angular/common/http/testing';
import {TestBed} from '@angular/core/testing';
import {afterEach, beforeEach, describe, expect, it} from 'vitest';

import {PublicDomainAvailability} from './public-domain-availability';

describe('PublicDomainAvailability (hl-67n.106.1.12)', () => {
  let availability: PublicDomainAvailability;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({providers: [provideHttpClient(), provideHttpClientTesting()]});
    availability = TestBed.inject(PublicDomainAvailability);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('is hidden until the server says it is offered', async () => {
    expect(availability.available()).toBe(false);
    const answer = availability.refresh();
    http.expectOne(r => r.url.endsWith('/api/v1/tsundoku/public-domain/available')).flush({available: true});
    expect(await answer).toBe(true);
    expect(availability.available()).toBe(true);
  });

  it('hides it again when it is switched off, or the server cannot be asked', async () => {
    const off = availability.refresh();
    http.expectOne(r => r.url.endsWith('/available')).flush({available: false});
    expect(await off).toBe(false);
    const failed = availability.refresh();
    http.expectOne(r => r.url.endsWith('/available')).flush('no', {status: 500, statusText: 'Server Error'});
    expect(await failed).toBe(false);
  });
});
