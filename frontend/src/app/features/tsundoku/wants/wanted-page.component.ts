import {Component, computed, inject, OnInit, signal} from '@angular/core';
import {DatePipe} from '@angular/common';
import {FormsModule} from '@angular/forms';
import {RouterLink} from '@angular/router';
import {TranslocoDirective, TranslocoService} from '@jsverse/transloco';
import {Button} from '@openng/optimus-ui/button';
import {InputText} from '@openng/optimus-ui/inputtext';
import {ProgressSpinner} from '@openng/optimus-ui/progressspinner';
import {Tab, TabList, TabPanel, TabPanels, Tabs} from '@openng/optimus-ui/tabs';
import {Tag} from '@openng/optimus-ui/tag';
import {Tooltip} from '@openng/optimus-ui/tooltip';

import {PageTitleService} from '../../../shared/service/page-title.service';
import {UserService} from '../../settings/user-management/user.service';
import {injectBookActionFeedback} from '../../book/service/book-action-feedback';
import {RequestView, WantFormats, WantView} from '../discovery/discovery.models';
import {DiscoveryService, discoveryProblem} from '../discovery/discovery.service';
import {formatPosition} from '../discovery/catalog-book-card.component';

/**
 * Tsundoku F3: your wishlist, and (admins) everyone's requests with Get and Decline.
 */
@Component({
  selector: 'app-wanted-page',
  imports: [DatePipe, FormsModule, RouterLink, TranslocoDirective, Button, InputText, ProgressSpinner, Tabs, TabList, Tab,
    TabPanels, TabPanel, Tag, Tooltip],
  templateUrl: './wanted-page.component.html',
  styleUrls: ['./wanted-page.component.scss'],
})
export class WantedPageComponent implements OnInit {
  private readonly discovery = inject(DiscoveryService);
  private readonly userService = inject(UserService);
  private readonly t = inject(TranslocoService);
  private readonly pageTitle = inject(PageTitleService);
  private readonly feedback = injectBookActionFeedback();

  readonly isAdmin = computed(() => !!this.userService.currentUser()?.permissions.admin);
  readonly mine = signal<WantView[] | null>(null);
  readonly requests = signal<RequestView[] | null>(null);
  readonly busy = signal<ReadonlySet<string>>(new Set());
  readonly importing = signal(false);
  readonly declineNote = signal('');
  readonly declining = signal<string | null>(null);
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
      this.requests.set(await this.discovery.requests());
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

  startDecline(catalogId: string): void {
    this.declineNote.set('');
    this.declining.set(catalogId);
  }

  async confirmDecline(r: RequestView): Promise<void> {
    await this.withBusy(r.catalogId, async () => {
      await this.discovery.decline(r.catalogId, this.declineNote().trim() || null);
      this.declining.set(null);
      this.feedback.show('success', 'tsundoku.wants.toast.declined', {title: r.title});
      await this.loadRequests();
    });
  }

  /** The formats an admin should fetch for a request: what the requesters asked for, if they agree. */
  requestFormats(r: RequestView): WantFormats {
    const asked = new Set(r.requesters.filter(q => q.status === 'WANTED').map(q => q.formats));
    return asked.size === 1 ? [...asked][0] : 'ANY';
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
