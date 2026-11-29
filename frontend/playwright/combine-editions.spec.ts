import {expect, test} from '@playwright/test';

import {seedAuthenticatedSession} from './login-and-books.fixture';
import {createCombineEditionsScenario, installCombineEditionsRoutes} from './combine-editions.fixture';

test.describe('combine editions (Tsundoku)', () => {
  test('an admin combines an audiobook with its ebook from the library menu', async ({page}) => {
    const scenario = createCombineEditionsScenario();
    await seedAuthenticatedSession(page);
    await installCombineEditionsRoutes(page, scenario);

    await page.goto('/dashboard');
    await page.getByRole('button', {name: 'More actions for Main Library'}).click();
    await page.getByRole('menuitem', {name: 'Manage Library'}).click();
    await page.getByRole('menuitem', {name: 'Combine Editions'}).click();

    const dialog = page.getByRole('dialog');
    await expect(dialog.getByRole('heading', {name: 'Combine Editions'})).toBeVisible();
    await expect(dialog.getByText('Jeff Hays')).toBeVisible();

    // the accessible name starts with the icon font's glyph
    await dialog.getByRole('button', {name: /^\W*Combine$/}).click();

    await expect(dialog.getByText('Everything is combined.')).toBeVisible();
    expect(scenario.combineRequests).toEqual([{ebookBookId: 931, audiobookBookId: 932}]);
  });
});
