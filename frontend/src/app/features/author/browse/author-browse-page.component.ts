import {Component, computed, inject, viewChild} from '@angular/core';
import {QueryClient} from '@tanstack/angular-query';
import {TranslocoPipe} from '@jsverse/transloco';
import {LucideEllipsis, LucideFunnel} from '@lucide/angular';

import {createBrowsePage} from '../../../shared/browse/browse-page';
import {
  BrowsePageComponent,
  BrowsePageToolbarDef,
  type BrowsePageMessages,
} from '../../../shared/browse/browse-page.component';
import {BrowseCardSizeMenuItemsComponent} from '../../../shared/browse/card-size-menu-items.component';
import {BrowseGridItemDef, BrowseGridSkeletonDef} from '../../../shared/browse/grid/grid.directives';
import {BrowseSortControlComponent} from '../../../shared/browse/sort-control.component';
import {createBrowseUrlState} from '../../../shared/browse/url-state';
import {LocalStorageService} from '../../../shared/service/local-storage.service';
import {UrlHelperService} from '../../../shared/service/url-helper.service';
import {AppButtonComponent} from '../../../shared/ui/button/app-button.component';
import {AppMenuSectionComponent} from '../../../shared/ui/menu/app-menu-section.component';
import {AppMenuTriggerDirective} from '../../../shared/ui/menu/app-menu-trigger.directive';
import {AppMenuComponent} from '../../../shared/ui/menu/app-menu.component';
import {ScalePreference} from '../../../shared/util/scale-preference.util';
import {AuthorCardSkeletonComponent} from '../components/author-card-skeleton.component';
import {AuthorCardComponent, authorCardPhotoSrc} from '../components/author-card.component';
import {AuthorMenuComponent} from '../components/author-menu.component';
import {authorCardHeightForWidth} from '../components/author-card.layout';
import {
  DEFAULT_AUTHOR_SORT_TERMS,
  type AuthorQueryFacetKey,
  type AuthorQuerySortKey,
} from '../data/author-query-params';
import {AuthorQueryService} from '../data/author-query.service';
import {type AuthorSummary} from '../data/author-query.models';
import {AuthorBrowseBulkBarComponent} from './author-browse-bulk-bar.component';
import {AUTHOR_FIELDS} from './author-browse-fields';
import {invalidateAuthorCollections} from '../data/author-query-cache';
import {UserService} from '../../settings/user-management/user.service';
import {AuthorInfoFetchComponent} from '../../tsundoku/authors/author-info-fetch.component';
import {createAuthorBrowseLabels} from './author-browse-labels';
import {Button} from '@openng/optimus-ui/button';
import {Tooltip} from '@openng/optimus-ui/tooltip';
import {CombineAuthorsLauncherService} from '../../tsundoku/authors/combine-authors-launcher.service';

const AUTHOR_MIN_SCALE = 0.7;
const AUTHOR_MAX_SCALE = 1.3;

const AUTHOR_BROWSE_MESSAGES: BrowsePageMessages = {
  empty: 'browse.author.empty',
  filteredEmpty: 'browse.author.filteredEmpty',
  loadError: 'browse.author.loadError',
  pageError: 'browse.author.pageError',
  searchPlaceholder: 'browse.rail.searchAuthors',
};

@Component({
  selector: 'app-author-browse-page',
  imports: [
    TranslocoPipe,
    LucideEllipsis,
    LucideFunnel,
    AppButtonComponent,
    AppMenuComponent,
    AppMenuSectionComponent,
    AppMenuTriggerDirective,
    BrowsePageComponent,
    BrowsePageToolbarDef,
    BrowseGridItemDef,
    BrowseGridSkeletonDef,
    BrowseSortControlComponent,
    BrowseCardSizeMenuItemsComponent,
    AuthorCardComponent,
    AuthorCardSkeletonComponent,
    AuthorBrowseBulkBarComponent,
    AuthorMenuComponent,
    AuthorInfoFetchComponent,
    // TSUNDOKU: the Combine Duplicates button (hl-67n.104)
    Button,
    Tooltip,
  ],
  templateUrl: './author-browse-page.component.html',
})
export class AuthorBrowsePageComponent {
  private readonly authorQuery = inject(AuthorQueryService);
  private readonly urlHelper = inject(UrlHelperService);
  private readonly localStorage = inject(LocalStorageService);
  private readonly userService = inject(UserService);
  private readonly queryClient = inject(QueryClient);
  // TSUNDOKU: Combine Duplicates (hl-67n.104)
  private readonly combineAuthors = inject(CombineAuthorsLauncherService);
  private readonly cardScale = new ScalePreference(this.localStorage, {
    storageKey: 'authorScalePreference',
    minScale: AUTHOR_MIN_SCALE,
    maxScale: AUTHOR_MAX_SCALE,
  });

  protected readonly messages = AUTHOR_BROWSE_MESSAGES;

  // Tsundoku: the bulk photo/bio fetch, for those who may edit metadata
  protected readonly canEditMetadata = computed(() => {
    const permissions = this.userService.currentUser()?.permissions;
    return !!permissions?.admin || !!permissions?.canEditMetadata;
  });

  // TSUNDOKU: Combine Duplicates (hl-67n.104)
  protected readonly isAdmin = computed(() => !!this.userService.currentUser()?.permissions.admin);

  protected openCombineAuthors(): void {
    void this.combineAuthors.open();
  }

  protected onAuthorInfoFetched(): void {
    void invalidateAuthorCollections(this.queryClient);
  }
  protected readonly sortField = AUTHOR_FIELDS.sortField;
  protected readonly estimateItemHeight = authorCardHeightForWidth;

  protected readonly authorMenu = viewChild(AuthorMenuComponent);
  protected readonly menuOpenAuthorId = computed(() => this.authorMenu()?.openAuthorId() ?? null);
  protected readonly labels = createAuthorBrowseLabels();
  protected readonly page = createBrowsePage<AuthorSummary, AuthorQueryFacetKey, AuthorQuerySortKey>({
    source: this.authorQuery,
    fields: AUTHOR_FIELDS,
    urlState: createBrowseUrlState(AUTHOR_FIELDS),
    facetDefinitions: this.labels.facetDefinitions,
    defaultSortTerms: () => DEFAULT_AUTHOR_SORT_TERMS,
    artworkUrls: (authors, lastVisibleIndex) => authors.slice(0, lastVisibleIndex + 1).flatMap(author => {
      const url = authorCardPhotoSrc(author, this.urlHelper);
      return url ? [url] : [];
    }),
    clickAwayExempt: 'app-author-card',
    selectionSuspended: () => this.menuOpenAuthorId() !== null,
    density: {
      baseWidth: 165,
      scale: this.cardScale.scaleFactor,
      minScale: AUTHOR_MIN_SCALE,
      maxScale: AUTHOR_MAX_SCALE,
      setScale: scale => this.cardScale.setScale(scale),
      mobileColumnsStorageKey: 'authorMobileColumnsPreference',
    },
  });

}
