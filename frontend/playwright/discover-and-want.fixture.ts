import type {Page, Route} from '@playwright/test';

import {createLoginAndBooksScenario, installLoginAndBooksRoutes} from './login-and-books.fixture';

// Tsundoku (hl-env.4): a reader browses an author from the catalogue and asks for a book.
// The app shell (settings, user, libraries) comes from the login-and-books scenario; this file
// answers only the fork's discovery and wishlist endpoints, and fails on anything else under them.

type Want = Record<string, unknown> & {id: number; catalogId: string; status: string};

export type DiscoverAndWantScenario = {
  shell: ReturnType<typeof createLoginAndBooksScenario>;
  authorPage: Record<string, unknown>;
  wants: Want[];
  /** Request bodies the app sent to POST /wants, for assertions. */
  wantRequests: Array<Record<string, unknown>>;
};

const now = '2026-11-21T20:00:00Z';
const source = {provider: 'hardcover', fetchedAt: now, stale: false, problem: null};

function book(id: number, title: string, readers: number, year: number | null, series: unknown[] = []): Record<string, unknown> {
  return {
    id: `hardcover:${id}`, title, subtitle: null, description: null, imageUrl: null, releaseYear: year,
    rating: 4.1, usersCount: readers, authors: [{id: 'hardcover:43', name: 'Charles Stross'}], series,
    compilation: false, hasEbook: true, hasAudiobook: true, isbns: [], url: null,
  };
}

const laundry = (position: number) => ({id: 'hardcover:1859', name: 'Laundry Files', position});

export function createDiscoverAndWantScenario(): DiscoverAndWantScenario {
  const shell = createLoginAndBooksScenario();
  // a reader, not an admin: Want asks; it does not fetch
  shell.user = {...shell.user, permissions: {...(shell.user['permissions'] as object), admin: false, canManageLibrary: false}};
  return {
    shell,
    authorPage: {
      author: {id: 'hardcover:43', name: 'Charles Stross', bio: 'Writes the Laundry Files.', imageUrl: null,
               booksCount: 140, knownFor: [], url: null},
      localAuthorId: null,
      groups: [{
        series: {id: 'hardcover:1859', name: 'Laundry Files', position: null},
        books: [
          {book: book(1, 'The Atrocity Archives', 917, 2004, [laundry(1)]), owned: {bookIds: [1], formats: ['EPUB']}, want: null, openRequests: 0},
          {book: book(2, 'The Jennifer Morgue', 400, 2006, [laundry(2)]), owned: null, want: null, openRequests: 0},
        ],
      }],
      collections: [],
      rarelyRead: [{book: book(3, 'Du bist tot', 1, 2009), owned: null, want: null, openRequests: 0}],
      ownedCount: 1,
      bookCount: 2,
      link: null,
      source,
    },
    wants: [],
    wantRequests: [],
  };
}

function asJson(route: Route, body: unknown, status = 200): Promise<void> {
  return route.fulfill({status, contentType: 'application/json', body: JSON.stringify(body)});
}

export async function installDiscoverAndWantRoutes(page: Page, scenario: DiscoverAndWantScenario): Promise<void> {
  await installLoginAndBooksRoutes(page, scenario.shell);
  // registered last, so it is asked first for the fork's own endpoints
  await page.route('**/api/v1/tsundoku/**', async route => {
    const request = route.request();
    // the app encodes the ':' in catalogue ids
    const pathname = decodeURIComponent(new URL(request.url()).pathname);
    const method = request.method();

    if (pathname === '/api/v1/tsundoku/discover/status' && method === 'GET') {
      await asJson(route, {provider: 'hardcover', configured: true, dailyRemaining: 900, dailyResetAt: null});
      return;
    }
    if (pathname === '/api/v1/tsundoku/discover/authors/hardcover:43' && method === 'GET') {
      await asJson(route, scenario.authorPage);
      return;
    }
    if (pathname === '/api/v1/tsundoku/wants' && method === 'GET') {
      await asJson(route, scenario.wants);
      return;
    }
    if (pathname === '/api/v1/tsundoku/wants' && method === 'POST') {
      const body = request.postDataJSON() as {catalogId: string; formats: string};
      scenario.wantRequests.push(body);
      const want: Want = {
        id: scenario.wants.length + 1, catalogId: body.catalogId, title: 'The Jennifer Morgue',
        authors: ['Charles Stross'], seriesName: 'Laundry Files', seriesPosition: 2, imageUrl: null,
        releaseYear: 2006, formats: body.formats, status: 'WANTED', origin: 'MANUAL', note: null,
        createdAt: now, decidedAt: null, owned: null,
      };
      scenario.wants.push(want);
      await asJson(route, want);
      return;
    }
    // the library choice on /wanted (hl-67n.101): one library, so nothing to choose and nothing shown
    if (pathname === '/api/v1/tsundoku/libraries/settings' && method === 'GET') {
      await asJson(route, {main: 1, mine: null, choices: [{id: 1, name: 'Library'}]});
      return;
    }
    // the sidebar asks whether Public Domain is offered (hl-67n.106.1.12); not here
    if (pathname === '/api/v1/tsundoku/public-domain/available' && method === 'GET') {
      await asJson(route, {available: false});
      return;
    }
    throw new Error(`Unhandled discover-and-want route: ${method} ${pathname}`);
  });
}
