import {CUSTOM_ELEMENTS_SCHEMA, signal} from '@angular/core';
import {ComponentFixture, TestBed} from '@angular/core/testing';
import {provideRouter} from '@angular/router';
import {MessageService} from '@openng/optimus-ui/api';
import {Button} from '@openng/optimus-ui/button';
import {SplitButton} from '@openng/optimus-ui/splitbutton';
import {Tag} from '@openng/optimus-ui/tag';
import {Tooltip} from '@openng/optimus-ui/tooltip';
import {afterEach, describe, expect, it, vi} from 'vitest';

import {getTranslocoModule} from '../../../core/testing/transloco-testing';
import {UserService} from '../../settings/user-management/user.service';
import {BookView, MyWant} from './discovery.models';
import {DiscoveryService} from './discovery.service';
import {WantActionsComponent} from './want-actions.component';

const book: BookView['book'] = {
  id: 'hardcover:1', title: 'Unsouled', subtitle: null, description: null, imageUrl: null, releaseYear: 2016,
  rating: null, usersCount: null, authors: [{id: 'hardcover:2', name: 'Will Wight'}], series: [], compilation: false,
  hasEbook: true, hasAudiobook: true, isbns: [], url: null,
};

function view(overrides: Partial<BookView> = {}): BookView {
  return {book, owned: null, want: null, openRequests: 0, ...overrides};
}

describe('WantActionsComponent', () => {
  const discovery = {want: vi.fn(), get: vi.fn(), removeWant: vi.fn()};

  afterEach(() => {
    vi.clearAllMocks();
    TestBed.resetTestingModule();
  });

  function render(bookView: BookView, admin: boolean): ComponentFixture<WantActionsComponent> {
    TestBed.configureTestingModule({
      imports: [WantActionsComponent, getTranslocoModule({translocoConfig: {reRenderOnLangChange: false}})],
      providers: [
        provideRouter([]),
        {provide: DiscoveryService, useValue: discovery},
        {provide: UserService, useValue: {currentUser: signal({id: 1, permissions: {admin}})}},
        {provide: MessageService, useValue: {add: vi.fn()}},
      ],
    });
    TestBed.overrideComponent(WantActionsComponent, {
      remove: {imports: [Button, SplitButton, Tag, Tooltip]},
      add: {schemas: [CUSTOM_ELEMENTS_SCHEMA]},
    });
    const fixture = TestBed.createComponent(WantActionsComponent);
    fixture.componentRef.setInput('view', bookView);
    fixture.detectChanges();
    return fixture;
  }

  function splitButtonIcons(fixture: ComponentFixture<WantActionsComponent>): string[] {
    const host: HTMLElement = fixture.nativeElement;
    return Array.from(host.querySelectorAll('p-splitbutton')).map(el => el.getAttribute('icon') ?? '');
  }

  it('offers only Want to a user who is not an admin', () => {
    const fixture = render(view(), false);

    expect(splitButtonIcons(fixture)).toEqual(['pi pi-heart']);
  });

  it('offers Want and Get to an admin', () => {
    const fixture = render(view(), true);

    expect(splitButtonIcons(fixture)).toEqual(['pi pi-heart', 'pi pi-download']);
  });

  it('never shows Get or the request count to a non-admin, even for a book others asked for', () => {
    const want: MyWant = {id: 5, status: 'WANTED', formats: 'ANY', note: null};
    const fixture = render(view({want, openRequests: 3}), false);
    const host: HTMLElement = fixture.nativeElement;

    expect(splitButtonIcons(fixture)).toEqual([]);
    expect(host.querySelector('p-tag[severity="warn"]')).toBeNull();
  });

  it('offers Request on an imported, list-only book to a non-admin, but not to an admin', () => {
    const want: MyWant = {id: 5, status: 'LISTED', formats: 'EBOOK', note: null};
    const friend: HTMLElement = render(view({want}), false).nativeElement;
    expect(friend.querySelector('p-button[icon="pi pi-send"]')).not.toBeNull();
    TestBed.resetTestingModule();

    const admin: HTMLElement = render(view({want}), true).nativeElement;
    expect(admin.querySelector('p-button[icon="pi pi-send"]')).toBeNull();
  });

  it('hides Get once the book is queued', () => {
    const want: MyWant = {id: 5, status: 'QUEUED', formats: 'EBOOK', note: null};
    const fixture = render(view({want}), true);

    expect(splitButtonIcons(fixture)).toEqual([]);
  });

  it('offers only the missing format for a book already in the library', () => {
    const fixture = render(view({owned: {bookIds: [7], formats: ['EBOOK']}}), true);
    const host: HTMLElement = fixture.nativeElement;

    expect(splitButtonIcons(fixture)).toEqual([]);
    expect(fixture.componentInstance.missingFormat()).toBe('AUDIOBOOK');
    expect(host.querySelector('p-button[icon="pi pi-plus"]')).not.toBeNull();
  });

  it('offers Get to an admin for a wanted audiobook when only the ebook is owned', () => {
    const owned = {bookIds: [7], formats: ['EBOOK']};
    const audiobook: MyWant = {id: 5, status: 'WANTED', formats: 'AUDIOBOOK', note: null};
    expect(splitButtonIcons(render(view({owned, want: audiobook}), true))).toEqual(['pi pi-download']);
    TestBed.resetTestingModule();

    const ebook: MyWant = {...audiobook, formats: 'EBOOK'};
    expect(splitButtonIcons(render(view({owned, want: ebook}), true))).toEqual([]);
  });

  it('sends a Want with the chosen format and reports the new state', async () => {
    discovery.want.mockResolvedValue({id: 9, status: 'WANTED', formats: 'AUDIOBOOK', note: null});
    const fixture = render(view(), false);
    const changed = vi.fn();
    fixture.componentInstance.changed.subscribe(changed);

    await fixture.componentInstance.doWant('AUDIOBOOK');

    expect(discovery.want).toHaveBeenCalledWith('hardcover:1', 'AUDIOBOOK');
    expect(changed).toHaveBeenCalledWith(expect.objectContaining({want: {id: 9, status: 'WANTED', formats: 'AUDIOBOOK', note: null}}));
  });

  it('lets a request for one format become one for both', () => {
    const ask = (want: MyWant, owned: BookView['owned'] = null) => {
      const can = render(view({want, owned}), false).componentInstance.canAskBoth();
      TestBed.resetTestingModule();
      return can;
    };
    expect(ask({id: 5, status: 'WANTED', formats: 'EBOOK', note: null})).toBe(true);
    expect(ask({id: 5, status: 'QUEUED', formats: 'AUDIOBOOK', note: null})).toBe(true);
    expect(ask({id: 5, status: 'WANTED', formats: 'BOTH', note: null})).toBe(false);
    expect(ask({id: 5, status: 'WANTED', formats: 'AUDIOBOOK', note: null}, {bookIds: [7], formats: ['EBOOK']})).toBe(false);
  });
});
