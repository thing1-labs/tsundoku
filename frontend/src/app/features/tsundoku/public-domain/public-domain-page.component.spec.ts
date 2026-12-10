import {CUSTOM_ELEMENTS_SCHEMA, signal} from '@angular/core';
import {ComponentFixture, TestBed} from '@angular/core/testing';
import {provideRouter} from '@angular/router';
import {MessageService} from '@openng/optimus-ui/api';
import {Button} from '@openng/optimus-ui/button';
import {InputText} from '@openng/optimus-ui/inputtext';
import {Tag} from '@openng/optimus-ui/tag';
import {afterEach, describe, expect, it, vi} from 'vitest';

import {getTranslocoModule} from '../../../core/testing/transloco-testing';
import {UserService} from '../../settings/user-management/user.service';
import {PublicDomainPageComponent} from './public-domain-page.component';
import {PdPage, PdTitle, PublicDomainService} from './public-domain.service';

const book: PdTitle = {source: 'gutenberg', id: '1342', title: 'Pride and Prejudice', authors: 'Jane Austen', language: 'en',
  subjects: '', issued: '1998-06-01', state: null};
const page: PdPage = {source: 'gutenberg', sources: ['gutenberg', 'wikisource'], titles: [book], more: false, unavailable: null, linkOnly: false,
  catalog: {source: 'gutenberg', fetchedAt: '2026-12-08T00:00:00Z', titles: 75000, lastError: null, refreshing: false}};

describe('PublicDomainPageComponent (hl-67n.105.4)', () => {
  const service = {titles: vi.fn(), add: vi.fn(), downloads: vi.fn()};

  afterEach(() => {
    vi.clearAllMocks();
    TestBed.resetTestingModule();
  });

  async function render(p: PdPage, permissions: Record<string, boolean> = {admin: false}): Promise<ComponentFixture<PublicDomainPageComponent>> {
    service.titles.mockResolvedValue(p);
    service.downloads.mockResolvedValue([]);
    TestBed.configureTestingModule({
      imports: [PublicDomainPageComponent, getTranslocoModule({translocoConfig: {reRenderOnLangChange: false}})],
      providers: [
        provideRouter([]),
        {provide: PublicDomainService, useValue: service},
        {provide: UserService, useValue: {currentUser: signal({permissions})}},
        {provide: MessageService, useValue: {add: vi.fn()}},
      ],
    });
    TestBed.overrideComponent(PublicDomainPageComponent, {
      remove: {imports: [Button, InputText, Tag]},
      add: {schemas: [CUSTOM_ELEMENTS_SCHEMA]},
    });
    const fixture = TestBed.createComponent(PublicDomainPageComponent);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture;
  }

  it('offers Add only to users with the upload right (hl-67n.106.1.10)', async () => {
    const browseOnly = await render(page, {admin: false, canUpload: false});
    expect(browseOnly.componentInstance.mayAdd()).toBe(false);
    expect(browseOnly.nativeElement.querySelector('p-button[icon="pi pi-plus"]')).toBeNull();
    TestBed.resetTestingModule();

    const uploader = await render(page, {admin: false, canUpload: true});
    expect(uploader.componentInstance.mayAdd()).toBe(true);
    expect(uploader.nativeElement.querySelector('p-button[icon="pi pi-plus"]')).not.toBeNull();
  });

  it('searches English books first and adds one with a click', async () => {
    const fixture = await render(page);
    expect(service.titles).toHaveBeenCalledWith('gutenberg', '', 'en', 0);
    service.add.mockResolvedValue({id: 1, source: 'gutenberg', sourceId: '1342', title: book.title, authors: book.authors,
      state: 'QUEUED', message: null, createdAt: '', updatedAt: ''});
    await fixture.componentInstance.add(book);
    expect(service.add).toHaveBeenCalledWith(book);
    expect(fixture.componentInstance.result()?.titles[0].state).toBe('QUEUED');
    expect(fixture.componentInstance.canAdd(fixture.componentInstance.result()!.titles[0])).toBe(false);
  });

  it('switches to Wikisource and asks for a search instead of listing a whole wiki', async () => {
    const fixture = await render(page);
    service.titles.mockResolvedValue({...page, source: 'wikisource', titles: [], catalog: null});
    fixture.componentInstance.chooseSource('wikisource');
    await fixture.whenStable();
    fixture.detectChanges();
    expect(service.titles).toHaveBeenLastCalledWith('wikisource', '', 'en', 0);
    expect(fixture.componentInstance.source()).toBe('wikisource');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('publicDomain.wikisourceHint');
  });

  it('links Standard Ebooks books to their page when they cannot be added here', async () => {
    const zeno = {...book, source: 'standard-ebooks', id: 'italo-svevo~confessions-of-zeno~beryl-de-zoete', title: 'Confessions of Zeno'};
    const fixture = await render({...page, source: 'standard-ebooks', sources: ['gutenberg', 'standard-ebooks'], titles: [zeno],
      catalog: null, linkOnly: true});
    const el = fixture.nativeElement as HTMLElement;
    const link = el.querySelector<HTMLAnchorElement>('a.open');
    expect(link?.href).toBe('https://standardebooks.org/ebooks/italo-svevo/confessions-of-zeno/beryl-de-zoete');
    expect(link?.rel).toContain('noopener');
    expect(el.querySelector('.title p-button')).toBeNull();
    expect(el.textContent).toContain('publicDomain.standardEbooksLinkOnly');
  });

  it('says when no admin has set it up', async () => {
    const fixture = await render({source: null, sources: [], titles: [], more: false, catalog: null, unavailable: 'notAdded', linkOnly: false});
    expect((fixture.nativeElement as HTMLElement).querySelector('.notice')).not.toBeNull();
  });
});
