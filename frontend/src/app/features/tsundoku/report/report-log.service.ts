import {HttpErrorResponse, HttpHandlerFn, HttpInterceptorFn, HttpRequest} from '@angular/common/http';
import {inject, Service} from '@angular/core';
import {tap} from 'rxjs';

export interface BrowserEntry {
  at: string;
  text: string;
}

/**
 * Tsundoku hl-67n.41: the browser's side of a problem report. Keeps the last few errors and
 * failed API calls in memory (never stored), so the report dialog can show what went wrong
 * just before the user opened it.
 */
@Service()
export class ReportLogService {
  static readonly MAX = 50;
  private readonly entries: BrowserEntry[] = [];

  error(error: unknown): void {
    const err = error instanceof Error ? error : undefined;
    const text = err ? `${err.name}: ${err.message}` : String(error);
    this.add(`error ${text}`);
  }

  failedRequest(method: string, url: string, status: number, requestId: string | null): void {
    const path = url.split('?')[0].replace(/^https?:\/\/[^/]+/, '');
    this.add(`${method} ${path} -> ${status === 0 ? 'no answer' : status}${requestId ? ` [${requestId}]` : ''}`);
  }

  snapshot(): BrowserEntry[] {
    return [...this.entries];
  }

  private add(text: string): void {
    this.entries.push({at: new Date().toISOString(), text});
    if (this.entries.length > ReportLogService.MAX) {
      this.entries.shift();
    }
  }
}

/** Notes every failed API call for the problem report; the request itself is not changed. */
export const reportInterceptor: HttpInterceptorFn = (req: HttpRequest<unknown>, next: HttpHandlerFn) => {
  const log = inject(ReportLogService);
  return next(req).pipe(
    tap({
      error: (e: unknown) => {
        if (e instanceof HttpErrorResponse) {
          log.failedRequest(req.method, req.url, e.status, e.headers.get('X-Request-Id'));
        }
      },
    }),
  );
};
