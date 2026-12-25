import AxeBuilder from '@axe-core/playwright';
import { expect, test } from '@playwright/test';

test('manager creates, edits and deactivates staff, which ends their running session', async ({
    page,
    browser,
}) => {
    await page.goto('/');
    const editor = page.getByRole('form', { name: 'Personaldaten' });
    await page.getByRole('link', { name: 'Personal' }).click();
    await expect(page.getByRole('heading', { name: 'Personal verwalten' })).toBeVisible();
    expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);

    // Create a second manager with an initial password.
    await page.getByRole('button', { name: 'Neue Person' }).click();
    await expect(page.getByRole('heading', { name: 'Person anlegen' })).toBeFocused();
    await editor.getByLabel('Name', { exact: true }).fill('Lena Leitung');
    await editor.getByLabel('E-Mail-Adresse').fill('lena@gig.local');
    await editor.getByLabel('Startpasswort').fill('lena-start-1');
    await editor.getByLabel('Leitung').check();
    expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);
    await editor.getByRole('button', { name: 'Person speichern' }).click();

    const card = page.getByRole('article').filter({ hasText: 'Lena Leitung' });
    await expect(card).toContainText('lena@gig.local');
    await expect(card).toContainText('Leitung');

    // The same email cannot be used twice, regardless of upper or lower case.
    await page.getByRole('button', { name: 'Neue Person' }).click();
    await editor.getByLabel('Name', { exact: true }).fill('Lena Doppelt');
    await editor.getByLabel('E-Mail-Adresse').fill('LENA@gig.local');
    await editor.getByLabel('Startpasswort').fill('lena-start-2');
    await editor.getByLabel('Service').check();
    await editor.getByRole('button', { name: 'Person speichern' }).click();
    await expect(page.getByRole('alert')).toContainText('bereits verwendet');
    await editor.getByRole('button', { name: 'Schließen' }).click();

    // Lena signs in with her initial password in her own browser.
    const lenaContext = await browser.newContext({
        storageState: { cookies: [], origins: [] },
        extraHTTPHeaders: {},
    });
    const lena = await lenaContext.newPage();
    await lena.goto('/login');
    await lena.getByLabel('E-Mail-Adresse', { exact: true }).fill('lena@gig.local');
    await lena.getByLabel('Passwort', { exact: true }).fill('lena-start-1');
    await lena.getByRole('button', { name: 'Anmelden', exact: true }).click();
    await expect(lena.getByText('Lena Leitung', { exact: true })).toBeVisible();

    // Edit: add the service role and find Lena by role filter.
    await card.getByRole('button', { name: 'Lena Leitung bearbeiten' }).click();
    await expect(page.getByRole('heading', { name: 'Person bearbeiten' })).toBeFocused();
    await expect(editor.getByLabel('Startpasswort')).toHaveCount(0);
    await editor.getByLabel('Service').check();
    await editor.getByRole('button', { name: 'Person speichern' }).click();
    await expect(card).toContainText('Leitung, Service');

    await page.getByRole('searchbox', { name: 'Name' }).fill('lena');
    await page.getByRole('combobox', { name: 'Rolle' }).selectOption('SERVICE');
    await page.getByRole('button', { name: 'Suchen' }).click();
    await expect(page.getByRole('article')).toHaveCount(1);

    // Deactivate after confirmation.
    await card.getByRole('button', { name: 'Lena Leitung deaktivieren' }).click();
    const dialog = page.getByRole('dialog', { name: 'Person deaktivieren?' });
    await expect(dialog).toBeVisible();
    expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);
    await dialog.getByRole('button', { name: 'Deaktivieren' }).click();
    await expect(dialog).toBeHidden();
    await expect(card.getByText('Inaktiv', { exact: true })).toBeVisible();

    // Lena's running session ends at once, not only at her next login.
    await lena.goto('/admin/staff');
    await expect(lena).toHaveURL(/\/login/);
    await lenaContext.close();

    await page.setViewportSize({ width: 390, height: 844 });
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(
        390,
    );
});

test('the last active manager cannot be deactivated', async ({ page }) => {
    await page.goto('/admin/staff');
    await page.getByRole('searchbox', { name: 'Name' }).fill('Demo Manager');
    await page.getByRole('button', { name: 'Suchen' }).click();

    const card = page.getByRole('article').filter({ hasText: 'Demo Manager' });
    await card.getByRole('button', { name: 'Demo Manager deaktivieren' }).click();
    const dialog = page.getByRole('dialog', { name: 'Person deaktivieren?' });
    await dialog.getByRole('button', { name: 'Deaktivieren' }).click();

    await expect(dialog.getByRole('alert')).toContainText('Rolle Leitung bleiben');
    await dialog.getByRole('button', { name: 'Abbrechen' }).click();
    await expect(card.getByText('Aktiv', { exact: true })).toBeVisible();
});
