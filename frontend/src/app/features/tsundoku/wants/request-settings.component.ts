import {Component, inject, OnInit, signal} from '@angular/core';
import {FormsModule} from '@angular/forms';
import {TranslocoDirective} from '@jsverse/transloco';
import {ToggleSwitch} from '@openng/optimus-ui/toggleswitch';

import {injectBookActionFeedback} from '../../book/service/book-action-feedback';
import {RequestSettings} from '../discovery/discovery.models';
import {DiscoveryService} from '../discovery/discovery.service';

/**
 * Tsundoku (hl-67n.44): admins' settings for user requests, on the Requests tab where requests are handled.
 * They apply whatever tool (if any) fetches the books, so they are not under Settings → Integrations.
 */
@Component({
  selector: 'app-request-settings',
  imports: [FormsModule, TranslocoDirective, ToggleSwitch],
  templateUrl: './request-settings.component.html',
  styleUrls: ['./request-settings.component.scss'],
})
export class RequestSettingsComponent implements OnInit {
  private readonly discovery = inject(DiscoveryService);
  private readonly feedback = injectBookActionFeedback();

  readonly settings = signal<RequestSettings | null>(null);

  ngOnInit(): void {
    void this.load();
  }

  async load(): Promise<void> {
    try {
      this.settings.set(await this.discovery.requestSettings());
    } catch (error) {
      this.feedback.error('tsundoku.wants.settings.toast.loadFailed', error);
    }
  }

  /** Saves on every change, like the other settings pages; on failure it shows what is stored again. */
  async change(patch: Partial<RequestSettings>): Promise<void> {
    const current = this.settings();
    if (!current) {
      return;
    }
    const next = {...current, ...patch};
    this.settings.set(next);
    try {
      this.settings.set(await this.discovery.saveRequestSettings(next));
    } catch (error) {
      this.settings.set(current);
      this.feedback.error('tsundoku.wants.settings.toast.saveFailed', error);
    }
  }
}
