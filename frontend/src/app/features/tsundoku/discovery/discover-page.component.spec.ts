import {CUSTOM_ELEMENTS_SCHEMA} from '@angular/core';
import {HttpErrorResponse} from '@angular/common/http';
import {TestBed} from '@angular/core/testing';
import {ActivatedRoute, convertToParamMap, provideRouter} from '@angular/router';
import {startWith, Subject} from 'rxjs';
import {MessageService} from '@openng/optimus-ui/api';
import {Button} from '@openng/optimus-ui/button';
import {InputText} from '@openng/optimus-ui/inputtext';
import {ProgressSpinner} from '@openng/optimus-ui/progressspinner';
import {Tag} from '@openng/optimus-ui/tag';
import {afterEach, describe, expect, it, vi} from 'vitest';

import {getTranslocoModule} from '../../../core/testing/transloco-testing';
import {PageTitleService} from '../../../shared/service/page-title.service';
import {DiscoverPageComponent} from './discover-page.component';
import {DiscoveryService} from './discovery.service';

describe('DiscoverPageComponent (hl-67n.24)', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('drops a provider problem when the search is cleared', async () => {
    const query = new Subject<ReturnType<typeof convertToParamMap>>();
    const quotaUsedUp = new HttpErrorResponse({status: 503, error: {reason: 'QUOTA_EXHAUSTED', message: '', retryAfter: null}});
    const discovery = {status: vi.fn().mockResolvedValue({configured: true}), search: vi.fn().mockRejectedValue(quotaUsedUp)};
    TestBed.configureTestingModule({
      imports: [DiscoverPageComponent, getTranslocoModule({translocoConfig: {reRenderOnLangChange: false}})],
      providers: [
        provideRouter([]),
        {provide: ActivatedRoute, useValue: {queryParamMap: query.pipe(startWith(convertToParamMap({q: 'dune'})))}},
        {provide: DiscoveryService, useValue: discovery},
        {provide: PageTitleService, useValue: {setPageTitle: vi.fn()}},
        {provide: MessageService, useValue: {add: vi.fn()}},
      ],
    });
    TestBed.overrideComponent(DiscoverPageComponent, {
      remove: {imports: [Button, InputText, ProgressSpinner, Tag]},
      add: {schemas: [CUSTOM_ELEMENTS_SCHEMA]},
    });
    const fixture = TestBed.createComponent(DiscoverPageComponent);
    fixture.detectChanges();
    await fixture.whenStable();
    expect(fixture.componentInstance.problem()?.reason).toBe('QUOTA_EXHAUSTED');

    query.next(convertToParamMap({}));
    fixture.detectChanges();
    await fixture.whenStable();
    expect(fixture.componentInstance.problem()).toBeNull();
  });
  it('shows "not set up" once, not again for each search (hl-67n.103.1)', async () => {
    const notSetUp = new HttpErrorResponse({status: 503, error: {reason: 'NOT_CONFIGURED', message: '', retryAfter: null}});
    const discovery = {status: vi.fn().mockResolvedValue({configured: false}), search: vi.fn().mockRejectedValue(notSetUp)};
    TestBed.configureTestingModule({
      imports: [DiscoverPageComponent, getTranslocoModule({translocoConfig: {reRenderOnLangChange: false}})],
      providers: [
        provideRouter([]),
        {provide: ActivatedRoute, useValue: {queryParamMap: new Subject().pipe(startWith(convertToParamMap({q: 'dune'})))}},
        {provide: DiscoveryService, useValue: discovery},
        {provide: PageTitleService, useValue: {setPageTitle: vi.fn()}},
        {provide: MessageService, useValue: {add: vi.fn()}},
      ],
    });
    TestBed.overrideComponent(DiscoverPageComponent, {
      remove: {imports: [Button, InputText, ProgressSpinner, Tag]},
      add: {schemas: [CUSTOM_ELEMENTS_SCHEMA]},
    });
    const fixture = TestBed.createComponent(DiscoverPageComponent);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    expect(fixture.componentInstance.problem()?.reason).toBe('NOT_CONFIGURED');
    expect(fixture.componentInstance.searchProblem()).toBeNull();
  });
});
