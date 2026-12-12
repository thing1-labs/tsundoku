import {Component, computed, DestroyRef, inject, OnInit, signal} from '@angular/core';
import {DatePipe} from '@angular/common';
import {FormsModule} from '@angular/forms';
import {RouterLink} from '@angular/router';
import {TranslocoDirective} from '@jsverse/transloco';
import {Button} from '@openng/optimus-ui/button';
import {InputText} from '@openng/optimus-ui/inputtext';
import {Tag} from '@openng/optimus-ui/tag';

import {UserService} from '../../settings/user-management/user.service';
import {injectBookActionFeedback} from '../../book/service/book-action-feedback';
import {PdDownload, PdPage, PdState, PdTitle, PublicDomainService} from './public-domain.service';

const LANGUAGES = ['', 'en', 'fr', 'de', 'es', 'it', 'nl', 'pt', 'fi', 'la', 'sv', 'zh'];
/** While the catalogue is being fetched, or books are on their way, look again this often. */
const POLL_MS = 10_000;

/**
 * hl-67n.105.4: Public Domain. Browse what the sources offer and add a book to the library with one click; no
 * admin approval (Jarod, 12-08). The server checks access, the daily limit and free space.
 */
@Component({
  selector: 'app-public-domain-page',
  imports: [DatePipe, FormsModule, RouterLink, TranslocoDirective, Button, InputText, Tag],
  templateUrl: './public-domain-page.component.html',
  styleUrls: ['./public-domain-page.component.scss'],
})
export class PublicDomainPageComponent implements OnInit {
  private readonly service = inject(PublicDomainService);
  private readonly users = inject(UserService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly feedback = injectBookActionFeedback();

  readonly languages = LANGUAGES;
  readonly source = signal('gutenberg');
  readonly query = signal('');
  readonly language = signal('en');
  readonly page = signal(0);
  readonly result = signal<PdPage | null>(null);
  readonly downloads = signal<PdDownload[]>([]);
  readonly loading = signal(false);
  readonly adding = signal<string | null>(null);
  readonly isAdmin = computed(() => this.users.currentUser()?.permissions.admin === true);
  /** Adding takes the upload right, as on the server (hl-67n.106.1.10); everyone may browse. */
  readonly mayAdd = computed(() => {
    const p = this.users.currentUser()?.permissions;
    return !!p && (p.admin || p.canUpload);
  });
  private timer: ReturnType<typeof setTimeout> | null = null;

  ngOnInit(): void {
    this.destroyRef.onDestroy(() => this.stopPolling());
    void this.search();
  }

  async search(page = 0): Promise<void> {
    this.page.set(page);
    this.loading.set(true);
    try {
      const r = await this.service.titles(this.source(), this.query(), this.language(), page);
      if (r.source) this.source.set(r.source);
      this.result.set(r);
      this.downloads.set(await this.service.downloads());
    } catch (error) {
      this.feedback.error('tsundoku.publicDomain.toast.loadFailed', error);
    } finally {
      this.loading.set(false);
      this.pollIfBusy();
    }
  }

  async add(t: PdTitle): Promise<void> {
    const key = `${t.source}:${t.id}`;
    if (this.adding()) return;
    this.adding.set(key);
    try {
      const d = await this.service.add(t);
      this.setState(t, d.state);
      this.downloads.set(await this.service.downloads());
      this.feedback.show('success', 'tsundoku.publicDomain.toast.added', {title: t.title});
      this.pollIfBusy();
    } catch (error) {
      this.feedback.error('tsundoku.publicDomain.toast.addFailed', error);
    } finally {
      this.adding.set(null);
    }
  }

  chooseSource(source: string): void {
    if (source === this.source()) return;
    this.source.set(source);
    void this.search(0);
  }

  stateKey(state: PdState | null): string {
    return state === null ? '' : `tsundoku.publicDomain.state.${state}`;
  }

  severity(state: PdState): 'success' | 'info' | 'danger' {
    if (state === 'DONE') return 'success';
    if (state === 'FAILED') return 'danger';
    return 'info';
  }

  /** Standard Ebooks' page for a book; its id is the book's slug with "~" for "/", checked by the server. */
  sourcePage(t: PdTitle): string {
    return `https://standardebooks.org/ebooks/${t.id.replaceAll('~', '/')}`;
  }

  canAdd(t: PdTitle): boolean {
    // a cancelled download can be added again (hl-67n.106.1.24)
    return t.state === null || t.state === 'FAILED' || t.state === 'CANCELLED';
  }

  year(issued: string | null): string {
    return issued ? issued.slice(0, 4) : '';
  }

  private setState(t: PdTitle, state: PdState): void {
    const r = this.result();
    if (!r) return;
    this.result.set({...r, titles: r.titles.map(x => (x.source === t.source && x.id === t.id ? {...x, state} : x))});
  }

  private pollIfBusy(): void {
    this.stopPolling();
    const busy = this.result()?.catalog?.refreshing === true
      || this.downloads().some(d => d.state === 'QUEUED' || d.state === 'DOWNLOADING');
    if (busy) {
      this.timer = setTimeout(() => void this.refreshQuietly(), POLL_MS);
    }
  }

  private async refreshQuietly(): Promise<void> {
    try {
      const page = await this.service.titles(this.source(), this.query(), this.language(), this.page());
      this.result.set(page);
      this.downloads.set(await this.service.downloads());
    } catch {
      // the next search shows the error; a background refresh stays quiet
    }
    this.pollIfBusy();
  }

  private stopPolling(): void {
    if (this.timer !== null) {
      clearTimeout(this.timer);
      this.timer = null;
    }
  }
}
