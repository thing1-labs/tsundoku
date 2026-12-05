import {Component, computed, inject, input, signal} from '@angular/core';
import {DatePipe} from '@angular/common';
import {TranslocoDirective, TranslocoService} from '@jsverse/transloco';
import {Button} from '@openng/optimus-ui/button';
import {MessageService} from '@openng/optimus-ui/api';

import {BookFile} from '../../book/model/book.model';

/** "1,234,567 KB" → "1.18 GB (1,234,567 KB)". */
export function describeSize(kb: number | null | undefined): string | null {
  if (kb == null) return null;
  const units = ['KB', 'MB', 'GB', 'TB'];
  let v = kb;
  let u = 0;
  while (v >= 1024 && u < units.length - 1) {
    v /= 1024;
    u++;
  }
  const short = u === 0 ? `${kb} KB` : `${v.toFixed(v >= 100 ? 0 : v >= 10 ? 1 : 2)} ${units[u]}`;
  return u === 0 ? short : `${short} (${kb.toLocaleString('en-US')} KB)`;
}

/** Folder part of a full path: "/books/a/b/c.epub" → "/books/a/b". */
export function folderOf(path: string | null | undefined): string | null {
  if (!path) return null;
  const i = path.lastIndexOf('/');
  return i > 0 ? path.slice(0, i) : null;
}

/**
 * Tsundoku: everything we know about one file of a book (full path, folder, size, type, added),
 * shown under the file's row on the book page's Files tab.
 */
@Component({
  selector: 'app-file-details',
  imports: [DatePipe, TranslocoDirective, Button],
  template: `
    <ng-container *transloco="let t; prefix: 'tsundoku.files'">
      <dl class="details">
        @if (showPath()) {
          <dt>{{ t('path') }}</dt>
          <dd class="path">
            <code>{{ file().filePath ?? '-' }}</code>
            @if (canCopy() && file().filePath) {
              <p-button icon="pi pi-copy" size="small" text severity="secondary" [ariaLabel]="t('copy')" [title]="t('copy')" (onClick)="copy()" />
            }
          </dd>
        }
        <dt>{{ t('fileName') }}</dt><dd><code>{{ file().fileName ?? '-' }}</code></dd>
        @if (folder()) {
          <dt>{{ t('folder') }}</dt><dd><code>{{ folder() }}</code></dd>
        }
        @if (libraryName()) {
          <dt>{{ t('library') }}</dt><dd>{{ libraryName() }}</dd>
        }
        <dt>{{ t('size') }}</dt><dd>{{ size() ?? '-' }}</dd>
        <dt>{{ t('type') }}</dt>
        <dd>{{ file().bookType ?? '-' }}@if (file().extension) { · .{{ file().extension }} }@if (file().folderBased) { · {{ t('folderBased') }} }</dd>
        @if (file().addedOn) {
          <dt>{{ t('added') }}</dt><dd>{{ file().addedOn | date: 'medium' }}</dd>
        }
        <dt>{{ t('ids') }}</dt><dd>{{ t('idsValue', { file: file().id, book: file().bookId }) }}</dd>
      </dl>
    </ng-container>
  `,
  styles: [`
    :host { display: block; }
    .details {
      display: grid; grid-template-columns: max-content minmax(0, 1fr); gap: 0.25rem 0.75rem;
      margin: 0.5rem 0 0; padding: 0.5rem 0.6rem; border-radius: 6px; font-size: 0.8rem;
      background: var(--p-content-hover-background, var(--surface-hover));
    }
    dt { font-weight: 600; color: var(--p-text-muted-color, var(--text-color-secondary)); }
    dd { margin: 0; min-width: 0; overflow-wrap: anywhere; }
    code { user-select: all; font-size: 0.78rem; }
    .path { display: flex; align-items: flex-start; gap: 0.25rem; }
    .path code { flex: 1 1 auto; }
    @media (width <= 480px) {
      .details { grid-template-columns: minmax(0, 1fr); }
      dd { margin-bottom: 0.3rem; }
    }
  `],
})
export class FileDetailsComponent {
  private readonly messages = inject(MessageService);
  private readonly t = inject(TranslocoService);

  readonly file = input.required<BookFile>();
  readonly libraryName = input<string | null | undefined>(null);

  // the server sends the bare name to those who may not see the path (hl-67n.75)
  readonly showPath = computed(() => this.file().filePath?.includes('/') ?? true);
  readonly folder = computed(() => folderOf(this.file().filePath));
  readonly size = computed(() => describeSize(this.file().fileSizeKb));
  // The Clipboard API only exists on https or localhost; elsewhere the path is select-all on click.
  readonly canCopy = signal(typeof navigator !== 'undefined' && !!navigator.clipboard);

  copy(): void {
    const path = this.file().filePath;
    if (!path) return;
    navigator.clipboard.writeText(path).then(
      () => this.messages.add({severity: 'success', summary: this.t.translate('tsundoku.files.copied'), life: 1500}),
      () => this.canCopy.set(false),
    );
  }
}
