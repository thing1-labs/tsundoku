import {inject, Service, signal} from '@angular/core';
import {EmailV2ProviderService} from '../../settings/email-v2/email-v2-provider/email-v2-provider.service';

/**
 * Whether the signed-in user has any e-mail provider to send with. The send menus checked only
 * the permission, so a user with the permission but no provider was offered Quick Send, which
 * failed, and Custom Send, which opened with an empty list (hl-67n.103.4).
 * null until known; the menus keep the item until the answer is "no".
 */
@Service()
export class EmailSendAvailabilityService {
  private readonly providers = inject(EmailV2ProviderService);
  private readonly state = signal<boolean | null>(null);
  private requested = false;

  available() {
    if (!this.requested) {
      this.requested = true;
      this.providers.getEmailProviders().subscribe({
        next: list => this.state.set(list.length > 0),
        // An error is not "no providers": leave the item, the send itself reports the reason.
        error: () => this.state.set(null),
      });
    }
    return this.state();
  }

  /** Settings → Email changed the list. */
  refresh(): void {
    this.requested = false;
    this.state.set(null);
  }
}
