import {inject} from '@angular/core';
import {CanActivateFn, Router, UrlTree} from '@angular/router';

import {PublicDomainAvailability} from './public-domain-availability';

/** TSUNDOKU hl-67n.106.1.12 (Jarod 12-10): the Public Domain page opens only while it is offered. */
export const publicDomainOffered: CanActivateFn = async (): Promise<boolean | UrlTree> => {
  const router = inject(Router);
  const availability = inject(PublicDomainAvailability);
  return (await availability.refresh()) ? true : router.parseUrl('/dashboard');
};
