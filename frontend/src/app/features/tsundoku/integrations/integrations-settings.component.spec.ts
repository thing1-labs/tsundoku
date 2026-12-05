import {CUSTOM_ELEMENTS_SCHEMA} from '@angular/core';
import {ComponentFixture, TestBed} from '@angular/core/testing';
import {MessageService} from '@openng/optimus-ui/api';
import {Button} from '@openng/optimus-ui/button';
import {InputText} from '@openng/optimus-ui/inputtext';
import {Tag} from '@openng/optimus-ui/tag';
import {afterEach, describe, expect, it, vi} from 'vitest';

import {getTranslocoModule} from '../../../core/testing/transloco-testing';
import {IntegrationsSettingsComponent} from './integrations-settings.component';
import {IntegrationService, IntegrationView} from './integration.service';

function view(id: number, name: string): IntegrationView {
  return {id, name, tokenHint: 'abcd', createdAt: '2026-11-30T12:00:00Z', lastUsedAt: null, revokedAt: null};
}

describe('IntegrationsSettingsComponent (hl-67n.44)', () => {
  const service = {list: vi.fn(), create: vi.fn(), revoke: vi.fn()};

  afterEach(() => {
    vi.clearAllMocks();
    TestBed.resetTestingModule();
  });

  async function render(): Promise<ComponentFixture<IntegrationsSettingsComponent>> {
    TestBed.configureTestingModule({
      imports: [IntegrationsSettingsComponent, getTranslocoModule({translocoConfig: {reRenderOnLangChange: false}})],
      providers: [
        {provide: IntegrationService, useValue: service},
        {provide: MessageService, useValue: {add: vi.fn()}},
      ],
    });
    TestBed.overrideComponent(IntegrationsSettingsComponent, {
      remove: {imports: [Button, InputText, Tag]},
      add: {schemas: [CUSTOM_ELEMENTS_SCHEMA]},
    });
    const fixture = TestBed.createComponent(IntegrationsSettingsComponent);
    fixture.detectChanges();
    await fixture.whenStable();
    return fixture;
  }

  it('shows a new token once, and forgets it when dismissed', async () => {
    service.list.mockResolvedValueOnce([]).mockResolvedValueOnce([view(1, 'Add-on')]);
    service.create.mockResolvedValue({integration: view(1, 'Add-on'), token: 'tsk_secret'});
    const fixture = await render();
    const c = fixture.componentInstance;

    c.name.set('  Add-on ');
    await c.create();
    expect(service.create).toHaveBeenCalledWith('Add-on');
    expect(c.created()?.token).toBe('tsk_secret');
    expect(c.name()).toBe('');
    expect(c.list()?.map(i => i.name)).toEqual(['Add-on']);

    c.created.set(null);
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).not.toContain('tsk_secret');
  });

  it('does not create a token without a name', async () => {
    service.list.mockResolvedValue([]);
    const c = (await render()).componentInstance;
    c.name.set('   ');
    await c.create();
    expect(service.create).not.toHaveBeenCalled();
  });

  it('revokes only on the second click', async () => {
    service.list.mockResolvedValue([view(7, 'Add-on')]);
    service.revoke.mockResolvedValue(undefined);
    const c = (await render()).componentInstance;

    await c.revoke(view(7, 'Add-on'));
    expect(service.revoke).not.toHaveBeenCalled();
    expect(c.revoking()).toBe(7);

    await c.revoke(view(7, 'Add-on'));
    expect(service.revoke).toHaveBeenCalledWith(7);
    expect(c.revoking()).toBeNull();
  });
});
