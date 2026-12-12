import {ComponentFixture, TestBed} from '@angular/core/testing';
import {MessageService} from '@openng/optimus-ui/api';
import {afterEach, describe, expect, it, vi} from 'vitest';

import {getTranslocoModule} from '../../../core/testing/transloco-testing';
import {UpdateCheckSettingComponent} from './update-check-setting.component';
import {UpdateCheckService} from './update-check.service';

describe('UpdateCheckSettingComponent (hl-67n.119)', () => {
  const service = {enabled: vi.fn(), setEnabled: vi.fn()};
  const messages = {add: vi.fn()};

  afterEach(() => {
    vi.clearAllMocks();
    TestBed.resetTestingModule();
  });

  async function render(): Promise<ComponentFixture<UpdateCheckSettingComponent>> {
    TestBed.configureTestingModule({
      imports: [UpdateCheckSettingComponent, getTranslocoModule({translocoConfig: {reRenderOnLangChange: false}})],
      providers: [
        {provide: UpdateCheckService, useValue: service},
        {provide: MessageService, useValue: messages},
      ],
    });
    const fixture = TestBed.createComponent(UpdateCheckSettingComponent);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture;
  }

  it('shows the saved state and turns the check off', async () => {
    service.enabled.mockResolvedValue(true);
    service.setEnabled.mockResolvedValue(false);
    const fixture = await render();
    const box: HTMLInputElement = fixture.nativeElement.querySelector('#tsundoku-update-check');
    expect(box.checked).toBe(true);

    box.checked = false;
    await fixture.componentInstance.toggle({target: box} as unknown as Event);
    expect(service.setEnabled).toHaveBeenCalledWith(false);
    expect(fixture.componentInstance.enabled()).toBe(false);
  });

  it('puts the box back when saving fails', async () => {
    service.enabled.mockResolvedValue(true);
    service.setEnabled.mockRejectedValue(new Error('down'));
    const fixture = await render();
    const box: HTMLInputElement = fixture.nativeElement.querySelector('#tsundoku-update-check');

    box.checked = false;
    await fixture.componentInstance.toggle({target: box} as unknown as Event);
    expect(box.checked).toBe(true);
    expect(fixture.componentInstance.enabled()).toBe(true);
    expect(messages.add).toHaveBeenCalledWith(expect.objectContaining({severity: 'error'}));
  });
});
