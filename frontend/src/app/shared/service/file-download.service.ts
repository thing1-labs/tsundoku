import {inject, Service} from '@angular/core';
import {DOCUMENT} from '@angular/common';
import {AuthService} from './auth.service';
import {API_CONFIG} from '../../core/config/api-config';

@Service()
export class FileDownloadService {
  private readonly document = inject(DOCUMENT);
  private readonly authService = inject(AuthService);

  downloadFile(url: string, filename: string): void {
    this.authService.ensureAccessToken().subscribe({
      // TSUNDOKU: the link gets the media-only token, renewed together with the API token (hl-67n.14)
      next: () => this.triggerDownload(url, filename, this.authService.getMediaToken() ?? ''),
      error: () => undefined
    });
  }

  private triggerDownload(url: string, filename: string, token: string): void {
    const link = this.document.createElement('a');
    link.href = this.appendToken(url, token);
    link.download = filename;
    link.click();
  }

  private appendToken(url: string, token: string): string {
    if (!url.startsWith(`${API_CONFIG.BASE_URL}/api/`)) {
      return url;
    }
    return `${url}${url.includes('?') ? '&' : '?'}token=${encodeURIComponent(token)}`;
  }
}
