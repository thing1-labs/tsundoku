import {expect, test, type Page} from '@playwright/test';

import {seedAuthenticatedSession} from './login-and-books.fixture';
import {createReadABookScenario, installReadABookRoutes} from './read-a-book.fixture';

// Foliate renders the book in an iframe inside closed shadow roots, which locators cannot enter.
// Playwright still tracks every frame, so the text is looked for frame by frame.
async function bookShows(page: Page, text: string): Promise<boolean> {
  for (const frame of page.frames()) {
    if (frame === page.mainFrame()) {
      continue;
    }
    const found = await frame.getByText(text, {exact: true}).count().catch(() => 0);
    if (found > 0) {
      return true;
    }
  }
  return false;
}

function savedPercentage(save: Record<string, unknown>): number {
  return Number((save['epubProgress'] as {percentage?: number} | undefined)?.percentage ?? -1);
}

test.describe('reading a book (Tsundoku)', () => {
  test('opens an EPUB, turns a page and saves progress', async ({page}) => {
    const scenario = createReadABookScenario();
    await seedAuthenticatedSession(page);
    await installReadABookRoutes(page, scenario);

    await page.goto('/ebook-reader/book/1');

    await expect.poll(() => bookShows(page, 'Chapter 1'), {timeout: 20_000}).toBe(true);
    await expect(page.getByText('The Mock EPUB')).toBeVisible();
    // opening the book saves the starting position
    await expect.poll(() => scenario.progressSaves.length, {timeout: 10_000}).toBeGreaterThan(0);
    const start = savedPercentage(scenario.progressSaves[scenario.progressSaves.length - 1]);

    await page.keyboard.press('ArrowRight');

    // a later position is saved, still in the first chapter, against the right file
    await expect.poll(() => Math.max(...scenario.progressSaves.map(savedPercentage)), {timeout: 15_000})
      .toBeGreaterThan(start);
    const last = scenario.progressSaves[scenario.progressSaves.length - 1];
    expect(last['bookId']).toBe(1);
    expect((last['epubProgress'] as {href: string}).href).toBe('OEBPS/ch1.xhtml');
    expect((last['fileProgress'] as {bookFileId: number}).bookFileId).toBe(11);
  });
});
