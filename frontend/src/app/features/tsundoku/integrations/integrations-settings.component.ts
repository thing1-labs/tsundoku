import {Component, inject, OnInit, signal} from '@angular/core';
import {DatePipe} from '@angular/common';
import {FormsModule} from '@angular/forms';
import {TranslocoDirective} from '@jsverse/transloco';
import {Button} from '@openng/optimus-ui/button';
import {InputText} from '@openng/optimus-ui/inputtext';
import {Tag} from '@openng/optimus-ui/tag';

import {injectBookActionFeedback} from '../../book/service/book-action-feedback';
import {CreatedIntegration, IntegrationService, IntegrationView} from './integration.service';

/**
 * Tsundoku (hl-67n.44): Settings → Integrations. Tokens for acquisition tools. A new token is shown once, here,
 * and never again; only its hash is stored.
 */
@Component({
  selector: 'app-integrations-settings',
  imports: [DatePipe, FormsModule, TranslocoDirective, Button, InputText, Tag],
  templateUrl: './integrations-settings.component.html',
  styleUrls: ['./integrations-settings.component.scss'],
})
export class IntegrationsSettingsComponent implements OnInit {
  private readonly service = inject(IntegrationService);
  private readonly feedback = injectBookActionFeedback();

  readonly list = signal<IntegrationView[] | null>(null);
  readonly name = signal('');
  readonly creating = signal(false);
  readonly created = signal<CreatedIntegration | null>(null);
  readonly copied = signal(false);
  readonly revoking = signal<number | null>(null);

  ngOnInit(): void {
    void this.load();
  }

  async load(): Promise<void> {
    try {
      this.list.set(await this.service.list());
    } catch (error) {
      this.feedback.error('tsundoku.integrations.toast.loadFailed', error);
    }
  }

  async create(): Promise<void> {
    const name = this.name().trim();
    if (!name || this.creating()) {
      return;
    }
    this.creating.set(true);
    try {
      this.created.set(await this.service.create(name));
      this.copied.set(false);
      this.name.set('');
      await this.load();
    } catch (error) {
      this.feedback.error('tsundoku.integrations.toast.createFailed', error);
    } finally {
      this.creating.set(false);
    }
  }

  async copy(token: string): Promise<void> {
    // The Clipboard API exists only on https or localhost; elsewhere the field is select-all and the user copies it.
    try {
      await navigator.clipboard.writeText(token);
      this.copied.set(true);
    } catch {
      this.copied.set(false);
    }
  }

  selectAll(event: Event): void {
    if (event.target instanceof HTMLInputElement) {
      event.target.select();
    }
  }

  async revoke(i: IntegrationView): Promise<void> {
    if (this.revoking() !== i.id) {
      this.revoking.set(i.id);   // first click asks, second click revokes
      return;
    }
    try {
      await this.service.revoke(i.id);
      this.revoking.set(null);
      if (this.created()?.integration.id === i.id) {
        this.created.set(null);
      }
      await this.load();
    } catch (error) {
      this.feedback.error('tsundoku.integrations.toast.revokeFailed', error);
    }
  }
}
