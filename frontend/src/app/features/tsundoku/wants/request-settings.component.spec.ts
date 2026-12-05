import {TestBed} from '@angular/core/testing';
import {MessageService} from '@openng/optimus-ui/api';
import {afterEach, describe, expect, it, vi} from 'vitest';

import {getTranslocoModule} from '../../../core/testing/transloco-testing';
import {RequestSettings} from '../discovery/discovery.models';
import {DiscoveryService} from '../discovery/discovery.service';
import {RequestSettingsComponent} from './request-settings.component';

describe('RequestSettingsComponent (hl-67n.44)', () => {
  const defaults: RequestSettings = {approveLateJoiners: true, ebookCopy: 'COPY', audiobookCopy: 'HARDLINK'};
  const discovery = {requestSettings: vi.fn(), saveRequestSettings: vi.fn()};

  afterEach(() => {
    vi.clearAllMocks();
    TestBed.resetTestingModule();
  });

  async function render(): Promise<RequestSettingsComponent> {
    discovery.requestSettings.mockResolvedValue(defaults);
    TestBed.configureTestingModule({
      imports: [RequestSettingsComponent, getTranslocoModule({translocoConfig: {reRenderOnLangChange: false}})],
      providers: [
        {provide: DiscoveryService, useValue: discovery},
        {provide: MessageService, useValue: {add: vi.fn()}},
      ],
    });
    const fixture = TestBed.createComponent(RequestSettingsComponent);
    fixture.detectChanges();
    await fixture.whenStable();
    return fixture.componentInstance;
  }

  it('saves a change, and puts the stored value back when saving fails', async () => {
    const c = await render();
    expect(c.settings()).toEqual(defaults);

    discovery.saveRequestSettings.mockResolvedValueOnce({...defaults, ebookCopy: 'HARDLINK'});
    await c.change({ebookCopy: 'HARDLINK'});
    expect(discovery.saveRequestSettings).toHaveBeenCalledWith({...defaults, ebookCopy: 'HARDLINK'});
    expect(c.settings()?.ebookCopy).toBe('HARDLINK');

    discovery.saveRequestSettings.mockRejectedValueOnce(new Error('offline'));
    await c.change({approveLateJoiners: false});
    expect(c.settings()?.approveLateJoiners).toBe(true);
  });
});
