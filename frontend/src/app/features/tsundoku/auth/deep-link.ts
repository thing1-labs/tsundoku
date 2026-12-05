const KEY = 'tsundoku.deepLink';

/** Tsundoku: the page asked for before signing in, opened after it (hl-67n.74). Lasts as long as the tab. */
export function rememberDeepLink(url: string | undefined): void {
  if (!url || url === '/' || url.startsWith('/dashboard')) return;
  try {
    sessionStorage.setItem(KEY, url);
  } catch {
    // without storage the dashboard opens
  }
}

/** Once; null when there is none. */
export function takeDeepLink(): string | null {
  try {
    const url = sessionStorage.getItem(KEY);
    sessionStorage.removeItem(KEY);
    return url && /^\/(?![/\\])/.test(url) ? url : null;
  } catch {
    return null;
  }
}
