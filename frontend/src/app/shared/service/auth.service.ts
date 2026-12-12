import { computed, inject, Service, Injector, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, tap, finalize, of, throwError } from 'rxjs';
import { catchError, map, shareReplay } from 'rxjs/operators';
import { RxStompService } from '../websocket/rx-stomp.service';
import { API_CONFIG } from '../../core/config/api-config';
import { createRxStompConfig } from '../websocket/rx-stomp.config';
import { Router } from '@angular/router';
import { PostLoginInitializerService } from '../../core/services/post-login-initializer.service';

/**
 * TSUNDOKU (hl-67n.14): the 30-day refresh token is an HttpOnly cookie the page cannot read. These
 * options ask the server for it (the header) and let the browser send and store it (credentials,
 * needed when the API is on another port, as in development).
 */
const COOKIE_SESSION = {headers: {'X-Tsundoku-Session': 'cookie'}, withCredentials: true};
/** Not a secret: marks that a cookie session exists, and changes with every login so a late refresh can tell. */
const SESSION_KEY = 'session_Internal';
/** Where upstream kept the refresh token itself; read once to move an old session to the cookie, then removed. */
const LEGACY_REFRESH_KEY = 'refreshToken_Internal';

function newSessionMarker(): string {
  return `${Date.now().toString(36)}-${Math.random().toString(36).slice(2)}`;
}

interface AccessTokenResponse {
  accessToken: string;
  refreshToken?: string; // TSUNDOKU: absent for the web app, which gets it as a cookie (hl-67n.14)
  isDefaultPassword?: boolean;
  expires?: number;
  // TSUNDOKU: media-only token for links (covers, files, audio), hl-67n.14
  mediaToken?: string;
}

export class StaleRefreshResponseError extends Error {
  constructor() {
    super('Refresh response belongs to a stale session');
  }
}

@Service()
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly injector = inject(Injector);
  private readonly router = inject(Router);
  private readonly postLoginInitializer = inject(PostLoginInitializerService);

  private readonly apiUrl = `${API_CONFIG.BASE_URL}/api/v1/auth`;
  private rxStompService?: RxStompService;
  private readonly _postLoginInitialized = signal(false);
  readonly postLoginInitialized = this._postLoginInitialized.asReadonly();
  private readonly _logoutInProgress = signal(false);
  readonly logoutInProgress = this._logoutInProgress.asReadonly();
  private refreshSessionRequest$?: Observable<AccessTokenResponse>;

  readonly token = signal<string | null>(this.getInternalAccessToken());
  readonly isAuthenticated = computed(() => !!this.token());

  internalLogin(credentials: { username: string; password: string }): Observable<AccessTokenResponse> {
    return this.http.post<AccessTokenResponse>(`${this.apiUrl}/login`, credentials, COOKIE_SESSION).pipe(
      tap((response) => {
        this.saveInternalTokenResponse(response);
        this.initializeWebSocketConnection();
        this.handleSuccessfulAuth();
      })
    );
  }

  private internalRefreshToken(sessionMarker: string): Observable<AccessTokenResponse> {
    // TSUNDOKU: the cookie carries the refresh token; a session from before keeps its old token in
    // localStorage, which goes once in the body and is then replaced by the cookie (hl-67n.14)
    const legacy = localStorage.getItem(LEGACY_REFRESH_KEY);
    const body = legacy ? { refreshToken: legacy } : {};
    return this.http.post<AccessTokenResponse>(`${this.apiUrl}/refresh`, body, COOKIE_SESSION).pipe(
      tap((response) => {
        this.saveInternalTokenResponse(response, sessionMarker);
      })
    );
  }

  ensureAccessToken(options: {forceRefresh?: boolean} = {}): Observable<string> {
    if (!options.forceRefresh && this.hasCurrentAccessToken()) {
      return of(this.getInternalAccessToken()!);
    }

    return this.refreshInternalSession().pipe(
      map(response => response.accessToken),
      catchError(error => {
        if (error instanceof StaleRefreshResponseError && this.hasCurrentAccessToken()) {
          return of(this.getInternalAccessToken()!);
        }

        return throwError(() => error);
      })
    );
  }

  refreshInternalSession(): Observable<AccessTokenResponse> {
    if (!this.getInternalRefreshToken()) {
      return throwError(() => new Error('No refresh token available'));
    }

    if (!this.refreshSessionRequest$) {
      const refreshToken = this.getInternalRefreshToken();
      if (!refreshToken) {
        return throwError(() => new Error('No refresh token available'));
      }

      this.refreshSessionRequest$ = this.internalRefreshToken(refreshToken).pipe(
        tap(() => this.initializeWebSocketConnection()),
        finalize(() => {
          this.refreshSessionRequest$ = undefined;
        }),
        shareReplay({bufferSize: 1, refCount: false})
      );
    }

    return this.refreshSessionRequest$;
  }

  ensureAuthenticated(): Observable<boolean> {
    return this.ensureAccessToken().pipe(
      map(() => true),
      catchError(() => {
        if (this.getInternalAccessToken() || this.getInternalRefreshToken()) {
          this.clearSession();
        }
        return of(false);
      })
    );
  }

  remoteLogin(): Observable<AccessTokenResponse> {
    return this.http.get<AccessTokenResponse>(`${this.apiUrl}/remote`, COOKIE_SESSION).pipe(
      tap((response) => {
        this.saveInternalTokenResponse(response);
        this.initializeWebSocketConnection();
        this.handleSuccessfulAuth();
      })
    );
  }

  saveInternalTokens(accessToken: string, refreshToken: string, accessTokenExpiry: number = 3600, isDefaultPassword: boolean = false, mediaToken: string | null = null): void {
    // TSUNDOKU: links get a media-only token; the API token never goes into a URL (hl-67n.14)
    if (mediaToken) {
      localStorage.setItem('mediaToken_Internal', mediaToken);
    } else {
      localStorage.removeItem('mediaToken_Internal');
    }

    // TSUNDOKU: a login starts a new cookie session; the refresh token itself is never stored here (hl-67n.14)
    void refreshToken;
    localStorage.setItem(SESSION_KEY, newSessionMarker());
    localStorage.removeItem(LEGACY_REFRESH_KEY);
    this.storeTokens(accessToken, accessTokenExpiry, isDefaultPassword);
  }

  private storeTokens(accessToken: string, accessTokenExpiry: number = 3600, isDefaultPassword: boolean = false): void {
    localStorage.setItem('accessToken_Internal', accessToken);
    localStorage.setItem('accessToken_Internal_Expiry', (Date.now() + (accessTokenExpiry * 1000)).toString());
    localStorage.setItem('authenticationIsDefaultPassword_Internal', isDefaultPassword ? 'true' : 'false')
    this.token.set(accessToken);
  }

  private saveInternalTokenResponse(response: AccessTokenResponse, expectedSession?: string): void {
    if (expectedSession !== undefined && expectedSession !== this.getInternalRefreshToken()) {
      throw new StaleRefreshResponseError();
    }

    // TSUNDOKU: the refresh token arrives as a cookie, so only the access token must be in the body (hl-67n.14)
    if (!response.accessToken) {
      this.clearSession();
      throw new Error('Authentication response did not include a complete token pair');
    }

    if (expectedSession === undefined) {
      this.saveInternalTokens(response.accessToken, '', response.expires, response.isDefaultPassword, response.mediaToken ?? null);
      return;
    }
    // a refresh keeps the session marker; an old session moves from localStorage to the cookie here
    if (!localStorage.getItem(SESSION_KEY)) {
      localStorage.setItem(SESSION_KEY, newSessionMarker());
    }
    localStorage.removeItem(LEGACY_REFRESH_KEY);
    if (response.mediaToken) {
      localStorage.setItem('mediaToken_Internal', response.mediaToken);
    } else {
      localStorage.removeItem('mediaToken_Internal');
    }
    this.storeTokens(response.accessToken, response.expires, response.isDefaultPassword);
  }

  getIsDefaultPassword(): boolean {
    const isDefaultPassword = localStorage.getItem('authenticationIsDefaultPassword_Internal') ?? 'false';
    return isDefaultPassword === 'true';
  }

  getInternalAccessTokenExpiry(): number | null {
    const expiry = Number.parseInt(localStorage.getItem('accessToken_Internal_Expiry') ?? '');
    return Number.isNaN(expiry) ? null : expiry;
  }

  getInternalAccessToken(): string | null {
    return localStorage.getItem('accessToken_Internal');
  }

  /** TSUNDOKU (hl-67n.14): the token for links. Never the API token: the server refuses that in a URL. */
  getMediaToken(): string | null {
    return localStorage.getItem('mediaToken_Internal');
  }

  /**
   * TSUNDOKU (hl-67n.14): not the refresh token any more (that is an HttpOnly cookie) but the marker
   * of a cookie session, or an old session's token until its first refresh moves it to the cookie.
   */
  getInternalRefreshToken(): string | null {
    return localStorage.getItem(SESSION_KEY) ?? localStorage.getItem(LEGACY_REFRESH_KEY);
  }

  hasCurrentAccessToken(): boolean {
    const accessToken = this.getInternalAccessToken();
    if (!accessToken) {
      return false;
    }

    const expiry = this.getInternalAccessTokenExpiry();
    return expiry == null || expiry > Date.now();
  }

  // TSUNDOKU: a reason is shown on the sign-in page, as forceLogout's is (hl-67n.120)
  logout(reason?: string): void {
    if (this._logoutInProgress()) return;
    this._logoutInProgress.set(true);

    // TSUNDOKU: the server revokes the cookie's refresh token and clears the cookie (hl-67n.14)
    const legacy = localStorage.getItem(LEGACY_REFRESH_KEY);
    this.http.post<{ logoutUrl: string | null }>(`${this.apiUrl}/logout`, legacy ? { refreshToken: legacy } : {}, COOKIE_SESSION)
      .pipe(finalize(() => {
        this._logoutInProgress.set(false);
      }))
      .subscribe({
        next: (response) => {
          this.clearSession();

          if (response.logoutUrl) {
            this.redirectTo(response.logoutUrl, true);
          } else {
            this.redirectTo(this.loginUrl(reason), true);
          }
        },
        error: () => {
          this.clearSession();

          this.redirectTo(this.loginUrl(reason), true);
        }
      });
  }

  forceLogout(reason: string): void {
    this._logoutInProgress.set(true);
    this.clearSession();
    this.redirectTo(this.loginUrl(reason), true);
  }

  private loginUrl(reason?: string): string {
    return reason ? `/login?reason=${encodeURIComponent(reason)}` : '/login';
  }

  protected redirectTo(url: string, replace = false): void {
    if (replace) {
      window.location.replace(url);
    } else {
      window.location.href = url;
    }
  }

  clearSessionOnLoginPage(): void {
    this.clearSession();
  }

  private clearSession(): void {
    this.refreshSessionRequest$ = undefined;
    localStorage.removeItem('accessToken_Internal');
    localStorage.removeItem('accessToken_Internal_Expiry');
    localStorage.removeItem(LEGACY_REFRESH_KEY);
    localStorage.removeItem(SESSION_KEY); // TSUNDOKU: hl-67n.14
    localStorage.removeItem('authenticationIsDefaultPassword_Internal');
    localStorage.removeItem('mediaToken_Internal'); // TSUNDOKU: hl-67n.14

    this.token.set(null);
    this._postLoginInitialized.set(false);
    this.getRxStompService().deactivate();
  }

  getRxStompService(): RxStompService {
    this.rxStompService ??= this.injector.get(RxStompService);
    return this.rxStompService;
  }

  initializeWebSocketConnection(): void {
    if (!this.hasCurrentAccessToken()) return;

    const token = this.getInternalAccessToken();
    if (!token) return;

    const stompService = this.getRxStompService();
    const config = createRxStompConfig(this);
    stompService.updateConfig(config);
    stompService.activate();

    if (!this._postLoginInitialized()) {
      this.handleSuccessfulAuth();
    }
  }

  private handleSuccessfulAuth() {
    if (this._postLoginInitialized()) return;
    this._postLoginInitialized.set(true);
    this.postLoginInitializer.initialize().subscribe({
      next: () => console.log('AuthService: Post-login initialization completed'),
      error: (err) => console.error('AuthService: Post-login initialization failed:', err)
    });
  }
}

export function websocketInitializer(authService: AuthService): () => void {
  return () => authService.initializeWebSocketConnection();
}
