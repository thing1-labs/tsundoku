import {CUSTOM_ELEMENTS_SCHEMA} from '@angular/core';
import {ComponentFixture, TestBed} from '@angular/core/testing';
import {MessageService} from '@openng/optimus-ui/api';
import {Button} from '@openng/optimus-ui/button';
import {InputText} from '@openng/optimus-ui/inputtext';
import {Tag} from '@openng/optimus-ui/tag';
import {afterEach, describe, expect, it, vi} from 'vitest';

import {getTranslocoModule} from '../../../core/testing/transloco-testing';
import {Added, Gallery, GalleryService, Manifest, Preview} from './gallery.service';
import {IntegrationGalleryComponent} from './integration-gallery.component';
import {IntegrationPanelComponent} from './integration-panel.component';

const manifest: Manifest = {
  id: 'tsumu', name: 'Tsumu', version: '1.0.0', kind: 'service', publisher: 'Tsundoku', description: null, homepage: null,
  contacts: [], scopes: ['queue:read'], library: null, settings: [], sources: null,
  service: {image: 'tsumu:latest', memoryMb: 64, imageMb: 46, compose: 'x'},
};

const empty: Gallery = {
  allowUnofficial: false, refreshedAt: null, refreshedFrom: null, installed: [],
  available: [{id: 'tsumu', name: 'Tsumu', version: '1.0.0', kind: 'service', publisher: 'Tsundoku', summary: 's',
    origin: 'BUNDLED', installedVersion: null, updateAvailable: false, comingSoon: false}],
};

describe('IntegrationGalleryComponent (hl-67n.105)', () => {
  const service = {
    gallery: vi.fn(), refresh: vi.fn(), allowUnofficial: vi.fn(), preview: vi.fn(), add: vi.fn(),
    previewFile: vi.fn(), addFile: vi.fn(), update: vi.fn(),
  };

  afterEach(() => {
    vi.clearAllMocks();
    TestBed.resetTestingModule();
  });

  async function render(): Promise<ComponentFixture<IntegrationGalleryComponent>> {
    service.gallery.mockResolvedValue(empty);
    TestBed.configureTestingModule({
      imports: [IntegrationGalleryComponent, getTranslocoModule({translocoConfig: {reRenderOnLangChange: false}})],
      providers: [
        {provide: GalleryService, useValue: service},
        {provide: MessageService, useValue: {add: vi.fn()}},
      ],
    });
    TestBed.overrideComponent(IntegrationGalleryComponent, {
      remove: {imports: [Button, InputText, Tag, IntegrationPanelComponent]},
      add: {schemas: [CUSTOM_ELEMENTS_SCHEMA]},
    });
    const fixture = TestBed.createComponent(IntegrationGalleryComponent);
    fixture.detectChanges();
    await fixture.whenStable();
    return fixture;
  }

  it('shows what an integration does before adding it, and adds only on confirm', async () => {
    const fixture = await render();
    const preview: Preview = {manifest, sha256: 'a'.repeat(64), official: true, installedVersion: null, changes: []};
    service.preview.mockResolvedValue(preview);
    await fixture.componentInstance.showPreview(empty.available[0]);
    expect(service.add).not.toHaveBeenCalled();
    expect(fixture.componentInstance.preview()?.manifest.id).toBe('tsumu');

    const added: Added = {detail: {integration: {id: 1, manifestId: 'tsumu', name: 'Tsumu', version: '1.0.0', kind: 'service',
      official: true, enabled: true, tokenHint: 'abcd', lastCheckIn: null, installedAt: '', comingSoon: false}, manifest, values: {}, secretsSet: {},
      sources: {}, compose: 'x'}, token: 'tok', composeWithToken: 'with tok'};
    service.add.mockResolvedValue(added);
    await fixture.componentInstance.confirmAdd();
    expect(service.add).toHaveBeenCalledWith('tsumu');
    expect(fixture.componentInstance.preview()).toBeNull();
    expect(fixture.componentInstance.added()?.token).toBe('tok');
  });

  it('says where the token goes, and copies the token alone or the snippet', async () => { // hl-67n.116
    const fixture = await render();
    fixture.componentInstance.tokenMade({detail: {integration: {id: 1, name: 'Tsumu'}}, token: 'tok',
      composeWithToken: 'with tok'} as unknown as Added);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelectorAll('ol.steps li').length).toBe(4);

    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, 'clipboard', {value: {writeText}, configurable: true});
    await fixture.componentInstance.copy('tok', 'token');
    expect(writeText).toHaveBeenLastCalledWith('tok');
    expect(fixture.componentInstance.copied()).toBe('token');

    fixture.componentInstance.tokenMade({detail: {integration: {id: 1, name: 'Tsumu'}}, token: 'tok2',
      composeWithToken: null} as unknown as Added);
    fixture.detectChanges();
    expect(fixture.componentInstance.copied()).toBeNull();
    expect(fixture.nativeElement.querySelectorAll('ol.steps li').length).toBe(3);
  });

  it('adds a file with the text that was previewed', async () => {
    const fixture = await render();
    const preview: Preview = {manifest, sha256: 'b'.repeat(64), official: false, installedVersion: null, changes: []};
    service.previewFile.mockResolvedValue(preview);
    const file = new File(['{"id":"tsumu"}'], 'tsundoku-integration.json', {type: 'application/json'});
    const input = document.createElement('input');
    input.type = 'file';
    Object.defineProperty(input, 'files', {value: [file]});
    await fixture.componentInstance.fileChosen({target: input} as unknown as Event);
    expect(service.previewFile).toHaveBeenCalledWith('{"id":"tsumu"}');

    service.addFile.mockResolvedValue({detail: {integration: {id: 2}}, token: null, composeWithToken: null});
    await fixture.componentInstance.confirmAdd();
    expect(service.addFile).toHaveBeenCalledWith('{"id":"tsumu"}');
    expect(service.add).not.toHaveBeenCalled();
  });
});
