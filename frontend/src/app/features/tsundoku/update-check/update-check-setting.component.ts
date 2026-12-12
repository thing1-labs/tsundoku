import {Component, inject, OnInit, signal} from '@angular/core';
import {TranslocoDirective} from '@jsverse/transloco';

import {injectBookActionFeedback} from '../../book/service/book-action-feedback';
import {UpdateCheckService} from './update-check.service';

/** Settings → Application: the switch for the update check (hl-67n.119). */
@Component({
  selector: 'app-update-check-setting',
  imports: [TranslocoDirective],
  templateUrl: './update-check-setting.component.html',
  styleUrls: ['./update-check-setting.component.scss'],
})
export class UpdateCheckSettingComponent implements OnInit {
  private readonly service = inject(UpdateCheckService);
  private readonly feedback = injectBookActionFeedback();

  /** null until loaded, so the box never shows a state the server did not say. */
  readonly enabled = signal<boolean | null>(null);

  ngOnInit(): void {
    void this.load();
  }

  private async load(): Promise<void> {
    try {
      this.enabled.set(await this.service.enabled());
    } catch (error) {
      this.feedback.error('tsundoku.updateCheck.toast.loadFailed', error);
    }
  }

  async toggle(event: Event): Promise<void> {
    const box = event.target;
    if (!(box instanceof HTMLInputElement)) return;
    const wanted = box.checked;
    try {
      this.enabled.set(await this.service.setEnabled(wanted));
      this.feedback.show('success', wanted ? 'tsundoku.updateCheck.toast.on' : 'tsundoku.updateCheck.toast.off');
    } catch (error) {
      box.checked = !wanted;
      this.feedback.error('tsundoku.updateCheck.toast.saveFailed', error);
    }
  }
}
