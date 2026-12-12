import type {Page, Route} from '@playwright/test';

import {createLoginAndBooksScenario, installLoginAndBooksRoutes} from './login-and-books.fixture';

// Tsundoku (hl-env.4): an admin combines an audiobook into the ebook of the same book, from the
// library's menu. The app shell comes from the login-and-books scenario; this file answers only
// the fork's editions endpoints, and fails on anything else under them.

export type CombineEditionsScenario = {
  shell: ReturnType<typeof createLoginAndBooksScenario>;
  suggestions: Array<Record<string, unknown>>;
  /** Request bodies the app sent to POST /combine, for assertions. */
  combineRequests: Array<Record<string, unknown>>;
};

function editionBook(id: number, formats: string[], narrator: string | null): Record<string, unknown> {
  return {
    id, title: 'Dungeon Crawler Carl', subtitle: null, authors: ['Matt Dinniman'],
    seriesName: 'Dungeon Crawler Carl', seriesNumber: 1, formats, narrator, coverUpdatedOn: null,
  };
}

export function createCombineEditionsScenario(): CombineEditionsScenario {
  const shell = createLoginAndBooksScenario();
  // the shell scenario has no library; the menu lives on one in the sidebar
  shell.libraries = [{id: 1, name: 'Main Library', icon: 'pi pi-book', iconType: 'PRIME_NG', watch: false,
                      paths: [{id: 1, path: '/books'}]}];
  return {
    shell,
    suggestions: [{
      confidence: 'HIGH',
      reasons: ['Same title', 'Same author', 'Same series and number'],
      ambiguous: false,
      ebook: editionBook(931, ['EPUB'], null),
      audiobook: editionBook(932, ['M4B'], 'Jeff Hays'),
    }],
    combineRequests: [],
  };
}

function asJson(route: Route, body: unknown, status = 200): Promise<void> {
  return route.fulfill({status, contentType: 'application/json', body: JSON.stringify(body)});
}

export async function installCombineEditionsRoutes(page: Page, scenario: CombineEditionsScenario): Promise<void> {
  await installLoginAndBooksRoutes(page, scenario.shell);
  // registered last, so it is asked first for the fork's own endpoints
  await page.route('**/api/v1/tsundoku/**', async route => {
    const request = route.request();
    const url = new URL(request.url());
    const method = request.method();

    if (url.pathname === '/api/v1/tsundoku/editions/suggestions' && method === 'GET') {
      await asJson(route, url.searchParams.get('libraryId') === '1' ? scenario.suggestions : []);
      return;
    }
    if (url.pathname === '/api/v1/tsundoku/editions/combine' && method === 'POST') {
      const body = request.postDataJSON() as {ebookBookId: number; audiobookBookId: number};
      scenario.combineRequests.push(body);
      scenario.suggestions = [];
      await asJson(route, {
        updatedBook: {...scenario.shell.books[0], id: body.ebookBookId},
        deletedSourceBookIds: [body.audiobookBookId],
      });
      return;
    }
    // the sidebar asks whether Public Domain is offered (hl-67n.106.1.12); not here
    if (url.pathname === '/api/v1/tsundoku/public-domain/available' && method === 'GET') {
      await asJson(route, {available: false});
      return;
    }
    throw new Error(`Unhandled combine-editions route: ${method} ${url.pathname}`);
  });
}
