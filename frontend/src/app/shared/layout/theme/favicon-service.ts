import {Service} from '@angular/core';

@Service()
export class FaviconService {
  private currentUrl?: string;

  // TSUNDOKU: temporary pile-of-books icon in place of upstream's logo (hl-67n.46). The two lower
  // books take the theme's colours; the top one stays amber, as in assets/logo.svg.
  private readonly svgTemplate = (startColor: string, endColor: string) => `
    <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 150 150" fill="none">
      <rect x="18" y="104" width="114" height="30" rx="5" fill="url(#favicon-gradient)"/>
      <rect x="34" y="70" width="98" height="30" rx="5" fill="url(#favicon-gradient)"/>
      <rect x="24" y="36" width="96" height="28" rx="5" fill="#D98C3F" transform="rotate(-9 75 50)"/>
      <defs>
        <linearGradient id="favicon-gradient" x1="75" y1="70" x2="75" y2="134" gradientUnits="userSpaceOnUse">
          <stop offset="0%" stop-color="${startColor}"/>
          <stop offset="100%" stop-color="${endColor}"/>
        </linearGradient>
      </defs>
    </svg>
  `;

  updateFavicon(startColor: string, endColor: string) {
    const svg = this.svgTemplate(startColor, endColor);
    const blob = new Blob([svg], {type: 'image/svg+xml'});
    const url = URL.createObjectURL(blob);

    if (this.currentUrl) {
      URL.revokeObjectURL(this.currentUrl);
    }

    let favicon = document.querySelector("link[rel~='icon'][type='image/svg+xml']") as HTMLLinkElement;
    if (!favicon) {
      favicon = document.createElement('link');
      favicon.rel = 'icon';
      document.head.appendChild(favicon);
    }

    favicon.type = 'image/svg+xml';
    favicon.href = url;
    this.currentUrl = url;
  }
}
