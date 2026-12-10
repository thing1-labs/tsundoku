import {HttpErrorResponse} from '@angular/common/http';
import {describe, expect, it} from 'vitest';

import {bookLoadProblem, retryUnlessClientError} from './book-unavailable';

const http = (status: number) => new HttpErrorResponse({status});

describe('bookLoadProblem', () => {
  it('tells a refusal and a missing book apart from other failures', () => {
    expect(bookLoadProblem(http(403))).toBe('forbidden');
    expect(bookLoadProblem(http(404))).toBe('missing');
    expect(bookLoadProblem(http(500))).toBe('other');
    expect(bookLoadProblem(new Error('x'))).toBe('other');
  });
});

describe('retryUnlessClientError', () => {
  it('does not retry a 4xx answer', () => {
    expect(retryUnlessClientError(0, http(403))).toBe(false);
    expect(retryUnlessClientError(0, http(404))).toBe(false);
  });

  it('retries other failures twice', () => {
    expect(retryUnlessClientError(0, http(503))).toBe(true);
    expect(retryUnlessClientError(1, new Error('network'))).toBe(true);
    expect(retryUnlessClientError(2, http(503))).toBe(false);
  });
});
