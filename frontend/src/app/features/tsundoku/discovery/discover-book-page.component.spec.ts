import {CUSTOM_ELEMENTS_SCHEMA} from '@angular/core';
import {TestBed} from '@angular/core/testing';
import {ActivatedRoute, convertToParamMap, provideRouter} from '@angular/router';
import {of} from 'rxjs';
import {MessageService} from '@openng/optimus-ui/api';
import {ProgressSpinner} from '@openng/optimus-ui/progressspinner';
import {afterEach, describe, expect, it, vi} from 'vitest';

import {getTranslocoModule} from '../../../core/testing/transloco-testing';
import {UserService} from '../../settings/user-management/user.service';
import {BookPage} from './discovery.models';
import {DiscoverBookPageComponent} from './discover-book-page.component';
import {DiscoveryService} from './discovery.service';
import {WantActionsComponent} from './want-actions.component';

describe('DiscoverBookPageComponent (hl-67n.24)', () => {
  afterEach(() => {
    vi.restoreAllMocks();
    TestBed.resetTestingModule();
  });

  it('lists series without a catalogue id and authors with the same name, each once', async () => {
    const page: BookPage = {
      book: {
        book: {
          id: 'hardcover:1', title: 'Omnibus', subtitle: null, description: null, imageUrl: null, releaseYear: 2020,
          rating: null, usersCount: null, compilation: true, hasEbook: true, hasAudiobook: false, isbns: [], url: null,
          authors: [{id: 'hardcover:2', name: 'J. Smith'}, {id: 'hardcover:3', name: 'J. Smith'}],
          series: [{id: null, name: 'First Series', position: 1}, {id: null, name: 'Second Series', position: 2}],
        },
        owned: null, want: null, openRequests: 0,
      },
      editions: [],
      source: {provider: 'hardcover', fetchedAt: '2026-11-27T00:00:00Z', stale: false, problem: null},
    } as unknown as BookPage;
    const errors = vi.spyOn(console, 'error').mockImplementation(() => undefined);
    const warnings = vi.spyOn(console, 'warn').mockImplementation(() => undefined);

    TestBed.configureTestingModule({
      imports: [DiscoverBookPageComponent, getTranslocoModule({translocoConfig: {reRenderOnLangChange: false}})],
      providers: [
        provideRouter([]),
        {provide: ActivatedRoute, useValue: {paramMap: of(convertToParamMap({catalogId: 'hardcover:1'}))}},
        {provide: DiscoveryService, useValue: {book: vi.fn().mockResolvedValue(page)}},
        {provide: UserService, useValue: {currentUser: () => null}},
        {provide: MessageService, useValue: {add: vi.fn()}},
      ],
    });
    TestBed.overrideComponent(DiscoverBookPageComponent, {
      remove: {imports: [ProgressSpinner, WantActionsComponent]},
      add: {schemas: [CUSTOM_ELEMENTS_SCHEMA]},
    });
    const fixture = TestBed.createComponent(DiscoverBookPageComponent);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    const host: HTMLElement = fixture.nativeElement;
    const series = Array.from(host.querySelectorAll('.series')).map(el => el.textContent?.trim());
    expect(series).toEqual(['First Series #1', 'Second Series #2']);
    expect(host.querySelector('.by')?.textContent?.match(/J\. Smith/g)).toHaveLength(2);
    const duplicateKey = [...errors.mock.calls, ...warnings.mock.calls].some(args => String(args[0]).includes('NG0955'));
    expect(duplicateKey).toBe(false);
  });
});
