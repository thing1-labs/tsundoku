import {Component, inject, OnInit} from '@angular/core';
import {Router} from '@angular/router';
import {TranslocoPipe} from '@jsverse/transloco';
import {OidcService} from '../oidc.service';
import {AuthService} from '../../../shared/service/auth.service';
import {takeDeepLink} from '../../../features/tsundoku/auth/deep-link';

@Component({
  selector: 'app-oidc-callback',
  templateUrl: './oidc-callback.component.html',
  styleUrls: ['./oidc-callback.component.scss'],
  imports: [TranslocoPipe]
})
export class OidcCallbackComponent implements OnInit {
  private readonly router = inject(Router);
  private readonly oidcService = inject(OidcService);
  private readonly authService = inject(AuthService);

  ngOnInit(): void {
    const params = new URLSearchParams(window.location.search);

    const error = params.get('error');
    if (error) {
      const description = params.get('error_description') || error;
      console.error('[OIDC Callback] Provider returned error:', error, description);
      this.router.navigate(['/login'], {queryParams: {oidcError: description}});
      return;
    }

    const code = params.get('code');
    const returnedState = params.get('state');

    if (!code || !returnedState) {
      console.error('[OIDC Callback] Missing code or state');
      this.router.navigate(['/login'], {queryParams: {oidcError: 'missing_code'}});
      return;
    }

    const pkceState = this.oidcService.retrievePkceState(returnedState);
    if (!pkceState) {
      console.error('[OIDC Callback] No PKCE state found for state parameter');
      this.router.navigate(['/login'], {queryParams: {oidcError: 'missing_pkce_state'}});
      return;
    }

    if (returnedState !== pkceState.state) {
      console.error('[OIDC Callback] State mismatch');
      this.router.navigate(['/login'], {queryParams: {oidcError: 'state_mismatch'}});
      return;
    }

    this.oidcService.exchangeCode(code, pkceState.codeVerifier, pkceState.nonce, pkceState.state).subscribe({
      next: (response) => {
        sessionStorage.removeItem('oidc_redirect_count');
        // TSUNDOKU: keep the media-only token for links (hl-67n.14)
        this.authService.saveInternalTokens(response.accessToken, response.refreshToken ?? '', response.expires, response.isDefaultPassword, response.mediaToken ?? null);
        this.authService.initializeWebSocketConnection();
        if (response.isDefaultPassword) {
          this.router.navigate(['/change-password']);
        } else {
          // TSUNDOKU: the page asked for before signing in (hl-67n.74)
          const deepLink = takeDeepLink();
          if (deepLink) {
            void this.router.navigateByUrl(deepLink);
          } else {
            this.router.navigate(['/dashboard']);
          }
        }
      },
      error: (err) => {
        console.error('[OIDC Callback] Token exchange failed', err);
        const errorMsg = err.error?.message || 'exchange_failed';
        this.router.navigate(['/login'], {queryParams: {oidcError: errorMsg}});
      }
    });
  }
}
