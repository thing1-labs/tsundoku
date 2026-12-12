import {Component, computed, inject, OnInit, signal} from '@angular/core';
import {DatePipe} from '@angular/common';
import {TranslocoDirective} from '@jsverse/transloco';
import {Button} from '@openng/optimus-ui/button';
import {InputText} from '@openng/optimus-ui/inputtext';
import {Tag} from '@openng/optimus-ui/tag';

import {injectBookActionFeedback} from '../../book/service/book-action-feedback';
import {Added, Available, Gallery, GalleryService, Preview} from './gallery.service';
import {IntegrationPanelComponent} from './integration-panel.component';

/** Manifests are small; anything bigger is not one (the server refuses above 64 KB too). */
const MAX_FILE_BYTES = 64 * 1024;

/**
 * hl-67n.105: Settings -> Integrations -> the gallery. Added integrations as collapsible panels; the
 * official list to browse and add from; a manifest file for unofficial ones. Every add shows what
 * the integration will contact and do first.
 */
@Component({
  selector: 'app-integration-gallery',
  imports: [DatePipe, TranslocoDirective, Button, InputText, Tag, IntegrationPanelComponent],
  templateUrl: './integration-gallery.component.html',
  styleUrls: ['./integration-gallery.component.scss'],
})
export class IntegrationGalleryComponent implements OnInit {
  private readonly service = inject(GalleryService);
  private readonly feedback = injectBookActionFeedback();

  readonly gallery = signal<Gallery | null>(null);
  readonly browsing = signal(false);
  readonly preview = signal<Preview | null>(null);
  /** The manifest text behind a file preview, kept until Add. */
  readonly previewFileText = signal<string | null>(null);
  readonly added = signal<Added | null>(null);
  readonly busy = signal(false);
  /** Which of the two was copied last: the token alone, or the compose snippet with it. */
  readonly copied = signal<'token' | 'compose' | null>(null);

  readonly updates = computed(() => new Set((this.gallery()?.available ?? []).filter(a => a.updateAvailable).map(a => a.id)));

  ngOnInit(): void {
    void this.load();
  }

  async load(): Promise<void> {
    try {
      this.gallery.set(await this.service.gallery());
    } catch (error) {
      this.feedback.error('tsundoku.gallery.toast.loadFailed', error);
    }
  }

  async refresh(): Promise<void> {
    await this.run(async () => this.gallery.set(await this.service.refresh()));
  }

  async setAllowUnofficial(allow: boolean): Promise<void> {
    await this.run(async () => this.gallery.set(await this.service.allowUnofficial(allow)));
  }

  async showPreview(a: Available): Promise<void> {
    await this.run(async () => {
      this.previewFileText.set(null);
      this.preview.set(await this.service.preview(a.id));
    });
  }

  async fileChosen(event: Event): Promise<void> {
    const input = event.target instanceof HTMLInputElement ? event.target : null;
    const file = input?.files?.[0];
    if (!input || !file) return;
    input.value = '';
    if (file.size > MAX_FILE_BYTES) {
      this.feedback.show('error', 'tsundoku.gallery.toast.fileTooLarge');
      return;
    }
    const text = await file.text();
    await this.run(async () => {
      this.preview.set(await this.service.previewFile(text));
      this.previewFileText.set(text);
    });
  }

  async confirmAdd(): Promise<void> {
    const p = this.preview();
    if (!p) return;
    const text = this.previewFileText();
    const installed = this.gallery()?.installed.find(i => i.manifestId === p.manifest.id);
    if (p.installedVersion !== null && installed && text === null) {
      // an update: the admin has just seen what changes
      await this.run(async () => {
        await this.service.update(installed.id);
        this.preview.set(null);
        this.feedback.show('success', 'tsundoku.gallery.toast.updated', {name: p.manifest.name, version: p.manifest.version});
        await this.load();
      });
      return;
    }
    await this.run(async () => {
      const result = text === null ? await this.service.add(p.manifest.id) : await this.service.addFile(text);
      this.preview.set(null);
      this.previewFileText.set(null);
      this.copied.set(null);
      this.added.set(result.token === null ? null : result);
      this.feedback.show('success', 'tsundoku.gallery.toast.added', {name: p.manifest.name});
      await this.load();
    });
  }

  tokenMade(a: Added): void {
    this.copied.set(null);
    this.added.set(a);
  }

  async copy(text: string, what: 'token' | 'compose'): Promise<void> {
    // The Clipboard API exists only on https or localhost; elsewhere the text is selectable.
    try {
      await navigator.clipboard.writeText(text);
      this.copied.set(what);
    } catch {
      this.copied.set(null);
    }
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
}
