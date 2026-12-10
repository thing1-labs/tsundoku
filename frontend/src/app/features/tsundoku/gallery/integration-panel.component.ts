import {Component, inject, input, output, signal} from '@angular/core';
import {DatePipe} from '@angular/common';
import {FormsModule} from '@angular/forms';
import {TranslocoDirective} from '@jsverse/transloco';
import {Button} from '@openng/optimus-ui/button';
import {InputText} from '@openng/optimus-ui/inputtext';
import {Tag} from '@openng/optimus-ui/tag';

import {injectBookActionFeedback} from '../../book/service/book-action-feedback';
import {ImportDestinationsService, LibraryChoice} from '../bookdrop/import-destinations.service';
import {Added, Detail, GalleryService, Installed, SettingSpec, SettingValue} from './gallery.service';
import {draftFrom, isEmptyUpdate, PanelDraft, problem, toUpdate} from './panel-form';

/**
 * hl-67n.105: one added integration on Settings -> Integrations. Collapsed by default; its settings are
 * loaded when it is opened. The form comes from the manifest; integrations have no screens of their own.
 */
@Component({
  selector: 'app-integration-panel',
  imports: [DatePipe, FormsModule, TranslocoDirective, Button, InputText, Tag],
  templateUrl: './integration-panel.component.html',
  styleUrls: ['./integration-panel.component.scss'],
})
export class IntegrationPanelComponent {
  private readonly service = inject(GalleryService);
  private readonly libraries = inject(ImportDestinationsService);
  private readonly feedback = injectBookActionFeedback();

  readonly installed = input.required<Installed>();
  readonly updateAvailable = input(false);
  readonly changed = output();
  readonly tokenMade = output<Added>();

  readonly detail = signal<Detail | null>(null);
  readonly draft = signal<PanelDraft | null>(null);
  readonly libraryChoices = signal<LibraryChoice[]>([]);
  readonly saving = signal(false);
  readonly removing = signal(false);
  readonly busy = signal(false);

  async toggled(event: Event): Promise<void> {
    if (event.target instanceof HTMLDetailsElement && event.target.open && this.detail() === null) {
      await this.load();
    }
  }

  async load(): Promise<void> {
    try {
      const d = await this.service.detail(this.installed().id);
      this.show(d);
      if ((d.manifest.settings ?? []).some(s => s.type === 'library')) {
        this.libraryChoices.set((await this.libraries.settings()).choices);
      }
    } catch (error) {
      this.feedback.error('tsundoku.gallery.toast.loadFailed', error);
    }
  }

  private show(d: Detail): void {
    this.detail.set(d);
    this.draft.set(draftFrom(d));
  }

  inputId(s: SettingSpec): string {
    return `int-${this.installed().id}-${s.key}`;
  }

  value(s: SettingSpec): SettingValue {
    return this.draft()?.values[s.key] ?? null;
  }

  setValue(s: SettingSpec, v: SettingValue): void {
    const d = this.draft();
    if (d) this.draft.set({...d, values: {...d.values, [s.key]: v}});
  }

  setSecret(s: SettingSpec, v: string): void {
    const d = this.draft();
    if (d) this.draft.set({...d, secrets: {...d.secrets, [s.key]: v}, clear: {...d.clear, [s.key]: false}});
  }

  clearSecret(s: SettingSpec): void {
    const d = this.draft();
    if (d) this.draft.set({...d, secrets: {...d.secrets, [s.key]: ''}, clear: {...d.clear, [s.key]: true}});
  }

  setSource(id: string, on: boolean): void {
    const d = this.draft();
    if (d) this.draft.set({...d, sources: {...d.sources, [id]: on}});
  }

  problemOf(s: SettingSpec): string | null {
    return s.type === 'secret' ? null : problem(s, this.value(s));
  }

  hasProblems(): boolean {
    return (this.detail()?.manifest.settings ?? []).some(s => this.problemOf(s) !== null);
  }

  async save(): Promise<void> {
    const d = this.detail();
    const draft = this.draft();
    if (!d || !draft || this.saving() || this.hasProblems()) return;
    const update = toUpdate(d, draft);
    if (isEmptyUpdate(update)) return;
    this.saving.set(true);
    try {
      this.show(await this.service.save(d.integration.id, update));
      this.feedback.show('success', 'tsundoku.gallery.toast.saved');
    } catch (error) {
      this.feedback.error('tsundoku.gallery.toast.saveFailed', error);
    } finally {
      this.saving.set(false);
    }
  }

  async setEnabled(on: boolean): Promise<void> {
    await this.run(async () => {
      this.show(await this.service.setEnabled(this.installed().id, on));
      this.changed.emit();
    });
  }

  async update(): Promise<void> {
    await this.run(async () => {
      this.show(await this.service.update(this.installed().id));
      this.changed.emit();
    });
  }

  async newToken(): Promise<void> {
    await this.run(async () => {
      const added = await this.service.newToken(this.installed().id);
      this.show(added.detail);
      this.tokenMade.emit(added);
    });
  }

  async remove(): Promise<void> {
    if (!this.removing()) {
      this.removing.set(true); // first click asks, second click removes
      return;
    }
    await this.run(async () => {
      await this.service.remove(this.installed().id);
      this.changed.emit();
    });
    this.removing.set(false);
  }

  isChecked(event: Event): boolean {
    return event.target instanceof HTMLInputElement && event.target.checked;
  }

  private async run(work: () => Promise<void>): Promise<void> {
    if (this.busy()) return;
    this.busy.set(true);
    try {
      await work();
    } catch (error) {
      this.feedback.error('tsundoku.gallery.toast.actionFailed', error);
    } finally {
      this.busy.set(false);
    }
  }

  asString(v: SettingValue): string {
    return v === null ? '' : String(v);
  }
}
