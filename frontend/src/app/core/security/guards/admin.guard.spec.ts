import {TestBed} from '@angular/core/testing';
import {ActivatedRouteSnapshot, Router, RouterStateSnapshot, UrlTree} from '@angular/router';
import {beforeEach, describe, expect, it, vi} from 'vitest';

import {UserService} from '../../../features/settings/user-management/user.service';
import {AdminGuard} from './admin.guard';

describe('AdminGuard (hl-67n.22)', () => {
  const route = {} as ActivatedRouteSnapshot;
  const state = {} as RouterStateSnapshot;
  const dashboard = {} as UrlTree;
  const router = {createUrlTree: vi.fn(() => dashboard)};
  const userService = {currentUser: vi.fn<() => {permissions: {admin: boolean}} | null>()};

  beforeEach(() => {
    router.createUrlTree.mockClear();
    userService.currentUser.mockReset();
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        {provide: Router, useValue: router},
        {provide: UserService, useValue: userService},
      ],
    });
  });

  const run = () => TestBed.runInInjectionContext(() => AdminGuard(route, state));

  it('lets an admin in', () => {
    userService.currentUser.mockReturnValue({permissions: {admin: true}});
    expect(run()).toBe(true);
  });

  it('sends everyone else to the dashboard', () => {
    userService.currentUser.mockReturnValue({permissions: {admin: false}});
    expect(run()).toBe(dashboard);
    userService.currentUser.mockReturnValue(null);
    expect(run()).toBe(dashboard);
    expect(router.createUrlTree).toHaveBeenCalledWith(['/dashboard']);
  });
});
