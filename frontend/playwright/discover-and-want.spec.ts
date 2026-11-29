import {expect, test} from '@playwright/test';

import {seedAuthenticatedSession} from './login-and-books.fixture';
import {createDiscoverAndWantScenario, installDiscoverAndWantRoutes} from './discover-and-want.fixture';

test.describe('discover and want (Tsundoku)', () => {
  test('an author page groups books by series and keeps rarely read records folded', async ({page}) => {
    await seedAuthenticatedSession(page);
    await installDiscoverAndWantRoutes(page, createDiscoverAndWantScenario());

    await page.goto('/discover/author/hardcover:43');

    await expect(page.getByRole('link', {name: 'Laundry Files'})).toBeVisible();
    await expect(page.getByText('The Atrocity Archives')).toBeVisible();
    await expect(page.getByText('The Jennifer Morgue')).toBeVisible();
    await expect(page.getByText('Du bist tot')).toHaveCount(0);

    await page.getByRole('button', {name: /Rarely read on Hardcover.*\(1\)/}).click();
    await expect(page.getByText('Du bist tot')).toBeVisible();
  });

  test('a reader asks for a book and finds it on the wishlist', async ({page}) => {
    const scenario = createDiscoverAndWantScenario();
    await seedAuthenticatedSession(page);
    await installDiscoverAndWantRoutes(page, scenario);

    await page.goto('/discover/author/hardcover:43');
    const card = page.locator('app-catalog-book-card').filter({hasText: 'The Jennifer Morgue'});
    await card.getByRole('button', {name: 'Want', exact: true}).click();

    await expect(card.getByRole('button', {name: 'Wanted'})).toBeVisible();
    expect(scenario.wantRequests).toEqual([{catalogId: 'hardcover:2', formats: 'ANY'}]);

    await page.goto('/wanted');
    await expect(page.getByText('The Jennifer Morgue')).toBeVisible();
  });
});
