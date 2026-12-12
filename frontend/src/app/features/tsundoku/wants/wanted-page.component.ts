import {Component, computed, inject, OnInit, signal} from '@angular/core';
import {DatePipe} from '@angular/common';
import {FormsModule} from '@angular/forms';
import {RouterLink} from '@angular/router';
import {TranslocoDirective, TranslocoService} from '@jsverse/transloco';
import {Button} from '@openng/optimus-ui/button';
import {Checkbox} from '@openng/optimus-ui/checkbox';
import {InputText} from '@openng/optimus-ui/inputtext';
import {ProgressSpinner} from '@openng/optimus-ui/progressspinner';
import {Tab, TabList, TabPanel, TabPanels, Tabs} from '@openng/optimus-ui/tabs';
import {Tag} from '@openng/optimus-ui/tag';
import {Tooltip} from '@openng/optimus-ui/tooltip';

import {PageTitleService} from '../../../shared/service/page-title.service';
import {UserService} from '../../settings/user-management/user.service';
import {injectBookActionFeedback} from '../../book/service/book-action-feedback';
import {OwnedView, RequestView, WantFormats, WantView} from '../discovery/discovery.models';
import {missingFormats, satisfies} from '../discovery/owned-formats';
import {DiscoveryService, discoveryProblem} from '../discovery/discovery.service';
import {formatPosition} from '../discovery/catalog-book-card.component';
import {approvable, pendingReports, retryable, SeriesGroup, seriesGroups} from './request-groups';
import {RequestSettingsComponent} from './request-settings.component';
import {AcquisitionEvent, AcquisitionStatus, IntegrationService} from '../integrations/integration.service';

/**
 * Tsundoku F3: your wishlist, and (admins) everyone's requests with Get and Decline.
 */
import {LibraryChoiceComponent} from './library-choice.component';

@Component({
  selector: 'app-wanted-page',
  imports: [LibraryChoiceComponent, DatePipe, FormsModule, RouterLink, TranslocoDirective, Button, Checkbox, InputText, ProgressSpinner, Tabs, TabList, Tab,
    TabPanels, TabPanel, Tag, Tooltip, RequestSettingsComponent],
  templateUrl: './wanted-page.component.html',
  styleUrls: ['./wanted-page.component.scss'],
})
export class WantedPageComponent implements OnInit {
  private readonly discovery = inject(DiscoveryService);
  private readonly integrations = inject(IntegrationService);
  private readonly userService = inject(UserService);
  private readonly t = inject(TranslocoService);
  private readonly pageTitle = inject(PageTitleService);
  private readonly feedback = injectBookActionFeedback();

  readonly isAdmin = computed(() => !!this.userService.currentUser()?.permissions.admin);
  readonly mine = signal<WantView[] | null>(null);
  /** Arrived wants are history, not list (hl-67n.13.2). */
  readonly open = computed(() => this.mine()?.filter(w => w.status !== 'ARRIVED') ?? null);
  readonly arrived = computed(() => (this.mine() ?? []).filter(w => w.status === 'ARRIVED')
    .sort((a, b) => (b.arrivedAt ?? '').localeCompare(a.arrivedAt ?? '')));
  readonly requests = signal<RequestView[] | null>(null);
  readonly busy = signal<ReadonlySet<string>>(new Set());
  readonly importing = signal(false);
  readonly declineNote = signal('');
  readonly declining = signal<string | null>(null);
  /** Admins only: what the acquisition tools last said about each queued book (hl-67n.44). Requesters never get this. */
  readonly downloads = signal<Readonly<Record<string, AcquisitionStatus[]>>>({});
  readonly historyFor = signal<string | null>(null);
  readonly showSettings = signal(false);
  /** Admins: the requests ticked for approval together (hl-67n.57). Ids no longer approvable are left out of selected(). */
  private readonly ticked = signal<ReadonlySet<string>>(new Set());
  readonly approvableIds = computed(() => (this.requests() ?? []).filter(approvable).map(r => r.catalogId));
  readonly selected = computed(() => this.approvableIds().filter(id => this.ticked().has(id)));
  readonly groups = computed(() => seriesGroups(this.requests() ?? []));
  readonly approving = signal(false);
  /** Admins: failed downloads, to retry together or a series at a time (hl-67n.67). */
  readonly failedIds = computed(() => (this.requests() ?? []).filter(r => retryable(r, this.downloads())).map(r => r.catalogId));
  readonly failedGroups = computed(() => seriesGroups(this.requests() ?? [], r => retryable(r, this.downloads())));
  readonly retrying = signal(false);
  readonly history = signal<AcquisitionEvent[] | null>(null);
  readonly openRequestCount = computed(() => (this.requests() ?? []).filter(r => r.status === 'WANTED').length);

  ngOnInit(): void {
    this.pageTitle.setPageTitle(this.t.translate('tsundoku.wants.page.title'));
    void this.loadMine();
    if (this.isAdmin()) {
      void this.loadRequests();
    }
  }

  async loadMine(): Promise<void> {
    try {
      this.mine.set(await this.discovery.myWants());
    } catch (error) {
      this.feedback.error('tsundoku.wants.toast.loadFailed', error);
    }
  }

  async loadRequests(): Promise<void> {
    try {
      const [requests, downloads] = await Promise.all([this.discovery.requests(), this.integrations.acquisitions()]);
      this.requests.set(requests);
      this.downloads.set(downloads);
    } catch (error) {
      this.feedback.error('tsundoku.wants.toast.loadFailed', error);
    }
  }

  /** What the library has, when it answers this request; null while the format asked for is missing. */
  inLibrary(w: WantView): OwnedView | null {
    return satisfies(w.owned, w.formats) ? w.owned : null;
  }

  requestInLibrary(r: RequestView): OwnedView | null {
    return missingFormats(r).length === 0 ? r.owned : null;
  }

  /** One report per format that is still missing; [] before the first report. */
  reports(catalogId: string, owned: OwnedView | null): AcquisitionStatus[] {
    return pendingReports(this.downloads()[catalogId], owned);
  }

  hasFailed(reports: readonly AcquisitionStatus[]): boolean {
    return reports.some(d => d.state === 'FAILED');
  }

  /** The tools named in these reports, each once: admins should see which component did the work (hl-67n.63). */
  tools(reports: readonly AcquisitionStatus[]): string {
    return [...new Set(reports.map(d => d.integration).filter(n => n !== null))].join(', ');
  }

  reportLabel(d: AcquisitionStatus | AcquisitionEvent): string {
    const state = this.t.translate('tsundoku.wants.download.' + d.state, {progress: d.progress ?? 0});
    return d.format ? this.t.translate('tsundoku.wants.download.forFormat.' + d.format, {state}) : state;
  }

  downloadSeverity(d: AcquisitionStatus): 'info' | 'warn' | 'success' | 'danger' {
    switch (d.state) {
      case 'SEARCHING': return 'info';
      case 'DOWNLOADING': return 'warn';
      case 'IMPORTED': return 'success';
      case 'FAILED': return 'danger';
    }
  }

  async toggleHistory(catalogId: string): Promise<void> {
    if (this.historyFor() === catalogId) {
      this.historyFor.set(null);
      return;
    }
    this.historyFor.set(catalogId);
    this.history.set(null);
    try {
      const events = await this.integrations.history(catalogId);
      if (this.historyFor() === catalogId) {
        this.history.set(events);
      }
    } catch (error) {
      this.feedback.error('tsundoku.wants.toast.loadFailed', error);
    }
  }

  seriesLabel(name: string | null, position: number | null): string | null {
    if (!name) return null;
    return position != null ? `${name} #${formatPosition(position)}` : name;
  }

  isBusy(key: string): boolean {
    return this.busy().has(key);
  }

  async remove(w: WantView): Promise<void> {
    await this.withBusy(w.catalogId, async () => {
      await this.discovery.removeWant(w.id);
      this.mine.update(list => (list ?? []).filter(x => x.id !== w.id));
    });
  }

  /** Turns a list-only entry (a Hardcover import) into a request the admins see. */
  async request(w: WantView): Promise<void> {
    await this.withBusy(w.catalogId, async () => {
      await this.discovery.want(w.catalogId, w.formats);
      this.feedback.show('success', 'tsundoku.wants.toast.requested', {title: w.title});
      await this.loadMine();
    });
  }

  async get(catalogId: string, formats: WantFormats, title: string): Promise<void> {
    await this.withBusy(catalogId, async () => {
      await this.discovery.get(catalogId, formats);
      this.feedback.show('success', 'tsundoku.wants.toast.queued', {title});
      await Promise.all([this.loadRequests(), this.loadMine()]);
    });
  }

  /** Admins: try a failed download again. The tool picks it up on its next look at the queue. */
  async retry(catalogId: string, title: string): Promise<void> {
    await this.withBusy(catalogId, async () => {
      await this.integrations.retry(catalogId);
      this.feedback.show('success', 'tsundoku.wants.toast.retry', {title});
      await this.loadRequests();
    });
  }

  /** One after the other; a book that can't be retried (it is no longer failed) does not stop the rest. */
  async retryAll(ids: readonly string[]): Promise<void> {
    if (!ids.length || this.retrying()) return;
    this.retrying.set(true);
    let done = 0;
    let failed = false;
    for (const id of ids) {
      try {
        await this.integrations.retry(id);
        done++;
      } catch (error) {
        if (!failed) this.feedback.error('tsundoku.wants.toast.failed', error);
        failed = true;
      }
    }
    if (done > 0) this.feedback.show('success', 'tsundoku.wants.toast.retryAll', {count: done});
    await this.loadRequests();
    this.retrying.set(false);
  }

  canApprove(r: RequestView): boolean {
    return approvable(r);
  }

  isTicked(id: string): boolean {
    return this.ticked().has(id);
  }

  tick(ids: readonly string[], on: boolean): void {
    this.ticked.update(s => {
      const next = new Set(s);
      for (const id of ids) {
        if (on) next.add(id);
        else next.delete(id);
      }
      return next;
    });
  }

  allTicked(ids: readonly string[]): boolean {
    return ids.length > 0 && ids.every(id => this.ticked().has(id));
  }

  toggleGroup(g: SeriesGroup): void {
    this.tick(g.ids, !this.allTicked(g.ids));
  }

  async approveSelected(): Promise<void> {
    const ids = this.selected();
    if (!ids.length || this.approving()) return;
    this.approving.set(true);
    try {
      const {approved} = await this.discovery.approve(ids);
      this.ticked.set(new Set());
      this.feedback.show('success', 'tsundoku.wants.toast.approved', {count: approved});
      await Promise.all([this.loadRequests(), this.loadMine()]);
    } catch (error) {
      this.feedback.error('tsundoku.wants.toast.failed', error);
    } finally {
      this.approving.set(false);
    }
  }

  startDecline(catalogId: string): void {
    this.declineNote.set('');
    this.declining.set(catalogId);
  }

  async confirmDecline(r: RequestView): Promise<void> {
    await this.withBusy(r.catalogId, async () => {
      const {declined} = await this.discovery.decline(r.catalogId, this.declineNote().trim() || null);
      this.declining.set(null);
      // hl-67n.107.1: say so when nothing changed, instead of a success that did not happen.
      this.feedback.show(declined > 0 ? 'success' : 'warn',
        declined > 0 ? 'tsundoku.wants.toast.declined' : 'tsundoku.wants.toast.nothingDeclined', {title: r.title});
      await this.loadRequests();
    });
  }

  /** The formats an admin should fetch for a request: what the requesters asked for, if they agree. */
  requestFormats(r: RequestView): WantFormats {
    const asked = new Set(r.requesters.filter(q => q.status === 'WANTED' && !satisfies(r.owned, q.formats)).map(q => q.formats));
    if (asked.size === 1) return [...asked][0];
    return asked.has('BOTH') || (asked.has('EBOOK') && asked.has('AUDIOBOOK')) ? 'BOTH' : 'ANY';
  }

  async importHardcover(): Promise<void> {
    this.importing.set(true);
    try {
      const result = await this.discovery.importHardcover();
      this.feedback.show('success', 'tsundoku.wants.toast.imported', {
        added: result.added, inLibrary: result.alreadyInLibrary, listed: result.alreadyListed,
      });
      await this.loadMine();
    } catch (error) {
      const p = discoveryProblem(error);
      if (p) {
        this.feedback.show('warn', 'tsundoku.wants.toast.importProblem', {
          reason: this.t.translate('tsundoku.discover.provider.problem.' + p.reason),
        });
      } else {
        this.feedback.error('tsundoku.wants.toast.importFailed', error);
      }
    } finally {
      this.importing.set(false);
    }
  }

  private async withBusy(key: string, action: () => Promise<void>): Promise<void> {
    if (this.isBusy(key)) return;
    this.busy.update(s => new Set(s).add(key));
    try {
      await action();
    } catch (error) {
      this.feedback.error('tsundoku.wants.toast.failed', error);
    } finally {
      this.busy.update(s => {
        const next = new Set(s);
        next.delete(key);
        return next;
      });
    }
  }
}
