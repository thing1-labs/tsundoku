import {inject} from '@angular/core';
import {CanActivateFn, Router} from '@angular/router';
import {UserService} from '../../../features/settings/user-management/user.service';

/** Tsundoku (hl-67n.22): pages for admins only, such as Review Matches. */
export const AdminGuard: CanActivateFn = () => {
  const user = inject(UserService).currentUser();
  if (user?.permissions.admin) {
    return true;
  }
  return inject(Router).createUrlTree(['/dashboard']);
};
