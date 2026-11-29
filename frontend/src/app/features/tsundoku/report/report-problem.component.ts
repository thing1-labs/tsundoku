import {Component, computed, inject, OnDestroy, OnInit, signal} from '@angular/core';
import {HttpClient} from '@angular/common/http';
import {FormsModule} from '@angular/forms';
import {TranslocoDirective} from '@jsverse/transloco';
import {Button} from '@openng/optimus-ui/button';
import {DynamicDialogRef} from '@openng/optimus-ui/dynamicdialog';

import {API_CONFIG} from '../../../core/config/api-config';
import {ReportLogService} from './report-log.service';
import {redact, withoutBookNames} from './report-text';
import {zip, ZipEntry} from './report-zip';

export interface ServerRequest {
  id: string;
  at: string;
  method: string;
  path: string;
  status: number;
  millis: number;
  log: string[];
}

export interface ReportContext {
  version: string;
  serverTime: string;
  requests: ServerRequest[];
}

interface Screenshot {
  name: string;
  url: string;
  data: Uint8Array;
}

const MAX_SCREENSHOTS = 5;
const MAX_SCREENSHOT_BYTES = 8 * 1024 * 1024;

/**
 * Tsundoku hl-67n.41: "Report a problem". The user says what happened, adds screenshots, and
 * sees every line that will be attached, already redacted, before saving one file to send us.
 */
@Component({
  selector: 'app-report-problem',
  imports: [FormsModule, TranslocoDirective, Button],
  templateUrl: './report-problem.component.html',
  styleUrls: ['./report-problem.component.scss'],
})
export class ReportProblemComponent implements OnInit, OnDestroy {
  private readonly http = inject(HttpClient);
  private readonly log = inject(ReportLogService);
  private readonly ref = inject(DynamicDialogRef, {optional: true});

  readonly happened = signal('');
  readonly expected = signal('');
  readonly includePage = signal(true);
  readonly includeBookNames = signal(false);
  readonly screenshots = signal<Screenshot[]>([]);
  readonly server = signal<ReportContext | null>(null);
  readonly serverUnavailable = signal(false);
  readonly tooBig = signal(false);
  private readonly page = typeof location === 'undefined' ? '' : location.pathname;
  private readonly openedAt = new Date().toISOString();
  private readonly browser = this.log.snapshot();

  readonly attachedText = computed(() => this.details());
  readonly reportText = computed(() => this.render());

  ngOnInit(): void {
    this.http.get<ReportContext>(`${API_CONFIG.BASE_URL}/api/v1/tsundoku/report/context`).subscribe({
      next: c => this.server.set(c),
      error: () => this.serverUnavailable.set(true),
    });
  }

  ngOnDestroy(): void {
    this.screenshots().forEach(s => URL.revokeObjectURL(s.url));
  }

  onPaste(event: ClipboardEvent): void {
    const files = Array.from(event.clipboardData?.items ?? [])
      .filter(i => i.kind === 'file' && i.type.startsWith('image/'))
      .map(i => i.getAsFile())
      .filter((f): f is File => !!f);
    if (files.length) {
      event.preventDefault();
      void this.addFiles(files);
    }
  }

  onFiles(input: HTMLInputElement): void {
    void this.addFiles(Array.from(input.files ?? []));
    input.value = '';
  }

  async addFiles(files: File[]): Promise<void> {
    this.tooBig.set(false);
    for (const f of files.filter(x => x.type.startsWith('image/'))) {
      if (this.screenshots().length >= MAX_SCREENSHOTS || f.size > MAX_SCREENSHOT_BYTES) {
        this.tooBig.set(true);
        continue;
      }
      const data = new Uint8Array(await f.arrayBuffer());
      const ext = f.type === 'image/jpeg' ? 'jpg' : 'png';
      const n = this.screenshots().length + 1;
      this.screenshots.update(list => [...list, {name: `screenshot-${n}.${ext}`, url: URL.createObjectURL(f), data}]);
    }
  }

  remove(shot: Screenshot): void {
    URL.revokeObjectURL(shot.url);
    this.screenshots.update(list => list.filter(s => s !== shot));
  }

  save(): void {
    const enc = new TextEncoder();
    const entries: ZipEntry[] = [{name: 'report.txt', data: enc.encode(this.reportText())}];
    this.screenshots().forEach(s => entries.push({name: s.name, data: s.data}));
    const blob = new Blob([zip(entries)], {type: 'application/zip'});
    const a = document.createElement('a');
    a.href = URL.createObjectURL(blob);
    a.download = `tsundoku-report-${this.openedAt.slice(0, 16).replace(/[-:T]/g, '')}.zip`;
    a.click();
    setTimeout(() => URL.revokeObjectURL(a.href), 10_000);
    this.ref?.close(true);
  }

  cancel(): void {
    this.ref?.close(false);
  }

  /** Everything attached automatically, as it will appear in the report. */
  details(): string {
    const lines: string[] = [];
    const s = this.server();
    lines.push(`Version: ${s?.version ?? 'unknown'}`);
    lines.push(`Browser: ${typeof navigator === 'undefined' ? '' : navigator.userAgent}`);
    if (this.includePage()) {
      lines.push(`Page: ${this.page}`);
    }
    lines.push(`Opened: ${this.openedAt}`);
    lines.push('', '-- Browser: errors and failed requests --');
    lines.push(...(this.browser.length ? this.browser.map(e => `${e.at} ${e.text}`) : ['(none)']));
    lines.push('', '-- Server: your last requests (newest first) --');
    if (this.serverUnavailable()) {
      lines.push('(the server could not be asked)');
    } else if (!s?.requests.length) {
      lines.push('(none)');
    }
    for (const r of s?.requests ?? []) {
      lines.push(`${r.at} ${r.method} ${r.path} -> ${r.status} (${r.millis} ms) [${r.id}]`);
      r.log.forEach(l => lines.push(`    ${l}`));
    }
    const text = redact(lines.join('\n'));
    return this.includeBookNames() ? text : withoutBookNames(text);
  }

  render(): string {
    return [
      'Tsundoku problem report',
      '',
      '-- What happened --',
      this.happened().trim() || '(not filled in)',
      '',
      '-- What you expected --',
      this.expected().trim() || '(not filled in)',
      '',
      `-- Screenshots: ${this.screenshots().length} --`,
      '',
      this.details(),
      '',
    ].join('\n');
  }
}
