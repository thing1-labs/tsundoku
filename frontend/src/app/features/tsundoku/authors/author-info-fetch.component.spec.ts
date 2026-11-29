import {CUSTOM_ELEMENTS_SCHEMA} from '@angular/core';
import {ComponentFixture, TestBed} from '@angular/core/testing';
import {ConfirmationService, MessageService} from '@openng/optimus-ui/api';
import {Button} from '@openng/optimus-ui/button';
import {ProgressBar} from '@openng/optimus-ui/progressbar';
import {Tooltip} from '@openng/optimus-ui/tooltip';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';

import {getTranslocoModule} from '../../../core/testing/transloco-testing';
import {AuthorInfoFetchComponent} from './author-info-fetch.component';
import {AuthorInfoService, AuthorInfoStatus} from './author-info.service';

function status(running: boolean, done = 0): AuthorInfoStatus {
  return {
    progress: {
      running, trigger: 'MANUAL', total: 10, done, updated: done, notFound: 0, failed: 0,
      hardcoverStopped: null, startedAt: null, finishedAt: null,
    },
    missing: running ? 10 - done : 0,
  };
}

/** A promise the test settles by hand, to hold a poll "in flight". */
function deferred<T>() {
  let resolve!: (v: T) => void;
  const promise = new Promise<T>(r => (resolve = r));
  return {promise, resolve};
}

describe('AuthorInfoFetchComponent (hl-67n.24)', () => {
  const service = {status: vi.fn(), start: vi.fn()};

  beforeEach(() => vi.useFakeTimers());

  afterEach(() => {
    vi.useRealTimers();
    vi.clearAllMocks();
    TestBed.resetTestingModule();
  });

  function render(): ComponentFixture<AuthorInfoFetchComponent> {
    TestBed.configureTestingModule({
      imports: [AuthorInfoFetchComponent, getTranslocoModule({translocoConfig: {reRenderOnLangChange: false}})],
      providers: [
        {provide: AuthorInfoService, useValue: service},
        {provide: ConfirmationService, useValue: {confirm: vi.fn()}},
        {provide: MessageService, useValue: {add: vi.fn()}},
      ],
    });
    TestBed.overrideComponent(AuthorInfoFetchComponent, {
      remove: {imports: [Button, ProgressBar, Tooltip]},
      add: {schemas: [CUSTOM_ELEMENTS_SCHEMA]},
    });
    const fixture = TestBed.createComponent(AuthorInfoFetchComponent);
    fixture.detectChanges();
    return fixture;
  }

  it('keeps showing a run when one poll fails, and picks it up again', async () => {
    service.status
      .mockResolvedValueOnce(status(true, 2))
      .mockRejectedValueOnce(new Error('backend restarting'))
      .mockResolvedValueOnce(status(true, 5));
    const fixture = render();
    await vi.advanceTimersByTimeAsync(0);
    expect(fixture.componentInstance.status()?.progress.done).toBe(2);

    await vi.advanceTimersByTimeAsync(2000); // the failed poll
    expect(fixture.componentInstance.status()).not.toBeNull();

    await vi.advanceTimersByTimeAsync(2000); // retried
    expect(fixture.componentInstance.status()?.progress.done).toBe(5);
    expect(service.status).toHaveBeenCalledTimes(3);
  });

  it('gives up after several failed polls in a row', async () => {
    service.status.mockResolvedValueOnce(status(true, 2)).mockRejectedValue(new Error('down'));
    const fixture = render();
    await vi.advanceTimersByTimeAsync(0);
    await vi.advanceTimersByTimeAsync(2000 * 10);
    expect(fixture.componentInstance.status()).toBeNull();
    expect(service.status).toHaveBeenCalledTimes(6); // first load, then 5 failures
  });

  it('hides itself when the first status request fails (no permission)', async () => {
    service.status.mockRejectedValue(new Error('403'));
    const fixture = render();
    await vi.advanceTimersByTimeAsync(0);
    await vi.advanceTimersByTimeAsync(10_000);
    expect(fixture.componentInstance.status()).toBeNull();
    expect(service.status).toHaveBeenCalledTimes(1);
  });

  it('never starts a poll while the previous one is still waiting for an answer', async () => {
    const slow = deferred<AuthorInfoStatus>();
    service.status.mockResolvedValueOnce(status(true, 1)).mockReturnValueOnce(slow.promise)
      .mockResolvedValue(status(false, 10));
    render();
    await vi.advanceTimersByTimeAsync(0);
    await vi.advanceTimersByTimeAsync(2000); // second poll starts and hangs
    await vi.advanceTimersByTimeAsync(10_000);
    expect(service.status).toHaveBeenCalledTimes(2);

    slow.resolve(status(true, 3));
    await vi.advanceTimersByTimeAsync(2000);
    expect(service.status).toHaveBeenCalledTimes(3);
  });
});
