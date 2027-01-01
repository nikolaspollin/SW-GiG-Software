import AxeBuilder from '@axe-core/playwright';
import { expect, test, type Page } from '@playwright/test';
import { latestInvitationLink } from './invitation-links';

async function signIn(page: Page, email: string, password: string) {
    await page.getByLabel('E-Mail-Adresse', { exact: true }).fill(email);
    await page.getByLabel('Passwort', { exact: true }).fill(password);
    await page.getByRole('button', { name: 'Anmelden', exact: true }).click();
}

test('manager invites, edits and deactivates staff, which ends their running session', async ({
    page,
    browser,
}) => {
    await page.goto('/');
    const editor = page.getByRole('form', { name: 'Personaldaten' });
    await page.getByRole('link', { name: 'Personal' }).click();
    await expect(page.getByRole('heading', { name: 'Personal verwalten' })).toBeVisible();
    expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);

    // Invite a second manager.
    await page.getByRole('button', { name: 'Neue Person' }).click();
    await expect(page.getByRole('heading', { name: 'Person anlegen' })).toBeFocused();
    await editor.getByLabel('Name', { exact: true }).fill('Lena Leitung');
    await editor.getByLabel('E-Mail-Adresse').fill('lena@gig.local');
    await editor.getByLabel('Leitung').check();
    expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);
    await editor.getByRole('button', { name: 'Person speichern' }).click();

    const card = page.getByRole('article').filter({ hasText: 'Lena Leitung' });
    await expect(card).toContainText('lena@gig.local');
    await expect(card).toContainText('Leitung');
    await expect(card).toContainText('Einladung nicht gesendet');
    await expect(page.locator('main > [role="status"]')).toContainText(
        'Sende die Einladung mit „Einladung senden“.',
    );
    const firstLink = await latestInvitationLink();
    expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);

    // A second invitation replaces the first link.
    await card.getByRole('button', { name: 'Einladung senden: Lena Leitung' }).click();
    await expect(page.locator('main > [role="status"]')).toContainText(
        'Die Einladung konnte nicht gesendet werden.',
    );
    const secondLink = await latestInvitationLink();
    expect(secondLink).not.toBe(firstLink);

    // The same email cannot be used twice, regardless of upper or lower case.
    await page.getByRole('button', { name: 'Neue Person' }).click();
    await editor.getByLabel('Name', { exact: true }).fill('Lena Doppelt');
    await editor.getByLabel('E-Mail-Adresse').fill('LENA@gig.local');
    await editor.getByLabel('Service').check();
    await editor.getByRole('button', { name: 'Person speichern' }).click();
    await expect(page.getByRole('alert')).toContainText('bereits verwendet');
    await editor.getByRole('button', { name: 'Schließen' }).click();

    // Lena opens both links in her own browser and chooses a password.
    const lenaContext = await browser.newContext({
        storageState: { cookies: [], origins: [] },
        extraHTTPHeaders: {},
    });
    const lena = await lenaContext.newPage();
    await lena.goto(firstLink);
    await expect(lena.getByRole('alert')).toContainText('ungültig oder abgelaufen');
    await lena.goto(secondLink);
    await expect(lena.getByText('lena@gig.local')).toBeVisible();
    await lena.getByLabel('Passwort', { exact: true }).fill('lena-first-1');
    await lena.getByLabel('Passwort wiederholen').fill('lena-first-1');
    expect((await new AxeBuilder({ page: lena }).analyze()).violations).toEqual([]);
    await lena.getByRole('button', { name: 'Passwort speichern' }).click();
    await expect(lena.getByRole('status')).toContainText('Dein Passwort ist gespeichert.');
    expect((await new AxeBuilder({ page: lena }).analyze()).violations).toEqual([]);
    await lena.reload();
    await expect(lena.getByRole('alert')).toContainText('ungültig oder abgelaufen');

    await lena.goto('/login');
    await signIn(lena, 'lena@gig.local', 'lena-first-1');
    await expect(lena.getByText('Lena Leitung', { exact: true })).toBeVisible();
    await page.getByRole('button', { name: 'Aktualisieren' }).click();
    await expect(card).not.toContainText('Einladung');

    // Lena maintains her own account and signs in again with the new password.
    await lena.getByRole('link', { name: 'Mein Konto' }).click();
    await expect(lena.getByRole('heading', { name: 'Mein Konto' })).toBeVisible();
    // As long as allowed and without spaces, so the width check below also covers the header.
    const longName = 'Lena' + 'chefin'.repeat(19);
    await lena.getByLabel('Name', { exact: true }).fill(longName);
    await lena.getByRole('button', { name: 'Name speichern' }).click();
    await expect(lena.getByRole('banner')).toContainText(longName);
    await lena.getByLabel('Aktuelles Passwort').fill('lena-first-1');
    await lena.getByLabel('Neues Passwort', { exact: true }).fill('lena-second-2');
    await lena.getByLabel('Neues Passwort wiederholen').fill('lena-second-2');
    expect((await new AxeBuilder({ page: lena }).analyze()).violations).toEqual([]);
    await lena.getByRole('button', { name: 'Passwort ändern' }).click();
    await expect(lena.getByRole('status')).toHaveText('Dein Passwort wurde geändert.');
    expect((await new AxeBuilder({ page: lena }).analyze()).violations).toEqual([]);
    await lena.setViewportSize({ width: 390, height: 844 });
    expect(await lena.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(
        390,
    );
    await lena.setViewportSize({ width: 1280, height: 720 });
    await lena.getByLabel('Name', { exact: true }).fill('Lena Leitung');
    await lena.getByRole('button', { name: 'Name speichern' }).click();
    await expect(lena.getByRole('banner')).toContainText('Lena Leitung');
    await lena.getByRole('button', { name: 'Abmelden', exact: true }).click();
    await signIn(lena, 'lena@gig.local', 'lena-second-2');
    await expect(lena.getByText('Lena Leitung', { exact: true })).toBeVisible();

    // Edit: add the service role and find Lena by role filter.
    await card.getByRole('button', { name: 'Lena Leitung bearbeiten' }).click();
    await expect(page.getByRole('heading', { name: 'Person bearbeiten' })).toBeFocused();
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
