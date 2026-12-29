import AxeBuilder from '@axe-core/playwright';
import { expect, test } from '@playwright/test';

// Start every test signed out like a real browser: no stored session and no test-only CSRF header.
test.use({ storageState: { cookies: [], origins: [] }, extraHTTPHeaders: {} });

test('staff sign in, reach the requested page and sign out again', async ({ page }) => {
    // Protected pages send signed-out visitors to the login screen.
    await page.goto('/admin/categories');
    await expect(page).toHaveURL(/\/login\?returnUrl=%2Fadmin%2Fcategories$/);
    await expect(page.getByRole('heading', { name: 'Anmelden', exact: true })).toBeVisible();
    expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);

    // Wrong credentials give one generic message and do not reveal whether the account exists.
    await page.getByLabel('E-Mail-Adresse', { exact: true }).fill('manager@gig.local');
    await page.getByLabel('Passwort', { exact: true }).fill('wrong-password');
    await page.getByRole('button', { name: 'Anmelden', exact: true }).click();
    await expect(page.getByRole('alert')).toHaveText('E-Mail-Adresse oder Passwort ist falsch.');

    // A correct login returns to the page that was requested first.
    await page.getByLabel('Passwort', { exact: true }).fill('gig-demo');
    await page.getByRole('button', { name: 'Anmelden', exact: true }).click();
    await expect(page).toHaveURL(/\/admin\/categories$/);
    await expect(page.getByText('Demo Manager', { exact: true })).toBeVisible();

    // Logout ends the server session, so protected pages are closed again.
    await page.getByRole('button', { name: 'Abmelden', exact: true }).click();
    await expect(page).toHaveURL(/\/login$/);
    await page.goto('/admin/menus');
    await expect(page).toHaveURL(/\/login\?returnUrl=%2Fadmin%2Fmenus$/);
});

test('staff without manager role cannot open management pages', async ({ page }) => {
    await page.goto('/login');
    await page.getByLabel('E-Mail-Adresse', { exact: true }).fill('kitchen@gig.local');
    await page.getByLabel('Passwort', { exact: true }).fill('gig-demo');
    await page.getByRole('button', { name: 'Anmelden', exact: true }).click();

    await expect(page).toHaveURL(/\/no-access$/);
    await expect(page.getByRole('heading', { name: 'Keine Berechtigung', exact: true })).toBeVisible();
    await expect(page.getByRole('link', { name: 'Kategorien', exact: true })).toHaveCount(0);
    expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);

    // Kitchen staff can reach product availability from their own navigation.
    await page.getByRole('link', { name: 'Produkt-Verfügbarkeit', exact: true }).click();
    await expect(page).toHaveURL(/\/service\/products$/);
    await expect(page.getByRole('heading', { name: 'Produktverfügbarkeit', exact: true })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Neues Produkt', exact: true })).toHaveCount(0);

    // Typing a management URL directly is blocked as well, not only the hidden navigation link.
    await page.goto('/admin/products');
    await expect(page).toHaveURL(/\/no-access$/);
});
