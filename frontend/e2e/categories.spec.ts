import AxeBuilder from '@axe-core/playwright';
import { expect, test } from '@playwright/test';

// Create, rename and archive a category through the real API. Exercise duplicate-name
// feedback and required-field validation along the way.
test('manager maintains standalone categories with unique names and readable archives', async ({
    page,
}) => {
    // Open category management through the navigation and verify its empty starting state.
    await page.goto('/');
    await page.getByRole('link', { name: 'Kategorien', exact: true }).click();

    await expect(page).toHaveURL(/\/admin\/categories$/);
    await expect(page.getByRole('link', { name: 'Kategorien', exact: true })).toHaveAttribute(
        'aria-current',
        'page',
    );
    await expect(page.getByText('Noch keine Kategorien vorhanden')).toBeVisible();

    // Create a draft with an independent display name and internal identifier.
    await page.getByRole('button', { name: 'Neue Kategorie', exact: true }).click();
    await page.getByLabel('Anzeigename', { exact: true }).fill('Getränke');
    await page.getByLabel('Interner Name', { exact: true }).fill('drinks');

    expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);
    await page.getByRole('button', { name: 'Kategorie speichern', exact: true }).click();

    let drinks = page
        .getByRole('article')
        .filter({ has: page.getByRole('heading', { name: 'Getränke', exact: true }) });
    await expect(drinks.getByText('Entwurf', { exact: true })).toBeVisible();

    // Rename and activate the category while keeping its internal name.
    await drinks.getByRole('button', { name: /bearbeiten/ }).click();
    await page.getByLabel('Anzeigename', { exact: true }).fill('Kalte Getränke');
    await page.getByLabel('Status', { exact: true }).selectOption('ACTIVE');
    await page.getByRole('button', { name: 'Kategorie speichern', exact: true }).click();

    drinks = page
        .getByRole('article')
        .filter({ has: page.getByRole('heading', { name: 'Kalte Getränke', exact: true }) });
    await expect(drinks.getByText('Aktiv', { exact: true })).toBeVisible();

    // Reload to verify that the renamed card still uses the original internal name.
    await page.reload();
    await expect(drinks.getByText('drinks', { exact: true })).toBeVisible();

    // The backend rejects duplicate internal names, and the editor keeps the entered data.
    await page.getByRole('button', { name: 'Neue Kategorie', exact: true }).click();
    await page.getByLabel('Anzeigename', { exact: true }).fill('Snacks');
    await page.getByLabel('Interner Name', { exact: true }).fill('drinks');
    await page.getByRole('button', { name: 'Kategorie speichern', exact: true }).click();

    await expect(page.getByRole('alert')).toContainText('bereits vergeben');
    await expect(page.getByLabel('Anzeigename', { exact: true })).toHaveValue('Snacks');

    // Correct the internal name and save the draft from the same editor.
    await page.getByLabel('Interner Name', { exact: true }).fill('snacks');
    await page.getByRole('button', { name: 'Kategorie speichern', exact: true }).click();

    const snacks = page
        .getByRole('article')
        .filter({ has: page.getByRole('heading', { name: 'Snacks', exact: true }) });
    await expect(snacks.getByText('Entwurf', { exact: true })).toBeVisible();

    // Submit a blank required field and check the editor with its validation error visible.
    await snacks.getByRole('button', { name: /bearbeiten/ }).click();
    await page.getByLabel('Anzeigename', { exact: true }).fill('');
    await page.getByRole('button', { name: 'Kategorie speichern', exact: true }).click();

    await expect(page.getByRole('alert')).toContainText('vervollständige');
    expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);

    // Discard the invalid edit before archiving the other category.
    await page
        .locator('app-category-editor')
        .getByRole('button', { name: 'Abbrechen', exact: true })
        .click();

    // Open the archive confirmation and check its accessibility.
    const deleteDrinks = drinks.getByRole('button', { name: /löschen/ });
    await deleteDrinks.click();
    const dialog = page.getByRole('dialog');

    expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);

    // Escape closes the archive confirmation.
    await page.keyboard.press('Escape');
    await expect(dialog).not.toBeVisible();

    // Reopen the confirmation and archive the category.
    await deleteDrinks.click();
    await dialog.getByRole('button', { name: 'Kategorie löschen', exact: true }).click();
    await expect(dialog).not.toBeVisible();
    await expect(drinks.getByText('Archiviert', { exact: true })).toBeVisible();

    // After a reload, the archived card is still visible and its edit and delete actions are gone.
    await page.reload();
    await expect(drinks.getByText('Archiviert', { exact: true })).toBeVisible();
    await expect(drinks.getByRole('button', { name: /bearbeiten|löschen/i })).toHaveCount(0);
});
