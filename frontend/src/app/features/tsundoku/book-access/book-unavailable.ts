import {HttpErrorResponse} from '@angular/common/http';

/** Why a book could not be shown: the server refused (403), it is gone (404), or anything else. */
export type BookLoadProblem = 'forbidden' | 'missing' | 'other';

export function bookLoadProblem(error: unknown): BookLoadProblem {
  if (error instanceof HttpErrorResponse) {
    if (error.status === 403) return 'forbidden';
    if (error.status === 404) return 'missing';
  }
  return 'other';
}

/** A 4xx answer will not change on a retry; retrying only kept the page spinning longer (hl-67n.106.1.6). */
export function retryUnlessClientError(failureCount: number, error: unknown): boolean {
  if (error instanceof HttpErrorResponse && error.status >= 400 && error.status < 500) return false;
  return failureCount < 2;
}
