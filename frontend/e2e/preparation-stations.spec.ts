import AxeBuilder from '@axe-core/playwright';
import { expect, test } from '@playwright/test';

test('manages a station and its rules against the real API', async ({ page, request }) => {
    const productId = 'c41e2713-3046-47a1-b0b0-1c25f776d04a';
    const category = await request.post('/api/categories', {
        data: {
            displayName: 'Alkoholfreie Getränke',
            internalName: 'station-drinks',
            lifecycleStatus: 'ACTIVE',
        },
    });
    expect(category.ok()).toBe(true);
    await page.goto('/');
    await page.getByRole('link', { name: 'Stationen' }).click();
    await page.getByRole('button', { name: 'Neue Station' }).click();
    await expect(page.getByRole('heading', { name: 'Station anlegen' })).toBeFocused();
    await page.getByLabel('Name der Station').fill('Schänke Gastraum');
    await page.getByLabel('Stationsart').selectOption('BAR');
    await page.getByLabel('Kapazität (gleichzeitige Aufträge)').fill('4');
    await page.getByRole('button', { name: 'Station speichern' }).click();

    const card = page.getByRole('article').filter({ hasText: 'Schänke Gastraum' });
    await expect(card.getByText('Offen', { exact: true })).toBeVisible();
    await expect(card.getByText('Offene Aufträge', { exact: true })).toBeVisible();
    await expect(card.getByText('4', { exact: true })).toBeVisible();

    const saveRule = page.getByRole('button', { name: 'Zuordnung speichern' });
    await page.getByLabel('Gilt für').selectOption('CATEGORY');
    await page
        .getByLabel('Kategorie', { exact: true })
        .selectOption({ label: 'Alkoholfreie Getränke (station-drinks)' });
    await saveRule.click();
    const categoryRule = page.getByRole('listitem').filter({ hasText: 'Alkoholfreie Getränke' });
    await expect(categoryRule).toBeVisible();

    const product = page.getByLabel('Produkt-ID (UUID)', { exact: true });
    await product.fill(productId);
    await saveRule.click();
    const rule = page.getByRole('listitem').filter({ hasText: productId });
    await expect(rule).toBeVisible();
    await product.fill(productId);
    await saveRule.click();
    await expect(page.getByRole('alert')).toContainText('bereits eine Zuordnung');
    await expect(product).toHaveValue(productId);

    await page.getByLabel('Neue Bestellungen annehmen').uncheck();
    await page.getByRole('button', { name: 'Station speichern' }).click();
    await expect(card).toContainText('Geschlossen');
    await page.reload();
    await card.getByRole('button', { name: 'Station Schänke Gastraum bearbeiten' }).click();
    await expect(categoryRule).toBeVisible();
    await expect(rule).toBeVisible();
    await rule.getByRole('button', { name: /bearbeiten/ }).click();
    await page.getByLabel('Zuordnung aktiv').uncheck();
    await saveRule.click();
    await expect(rule).toContainText('Inaktiv');

    await page.setViewportSize({ width: 390, height: 844 });
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(
        390,
    );
    expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);
    await rule.getByRole('button', { name: /entfernen/ }).click();
    await expect(rule).toHaveCount(0);

    await page.getByLabel('Station aktiv', { exact: true }).uncheck();
    await page.getByRole('button', { name: 'Station speichern' }).click();
    await expect(card).toContainText('Inaktiv');
    await page.getByRole('button', { name: 'Schließen', exact: true }).click();
    const status = page.getByRole('combobox', { name: 'Status', exact: true });
    await status.selectOption('true');
    await page.getByRole('button', { name: 'Suchen' }).click();
    await expect(card).toHaveCount(0);
    await status.selectOption('false');
    await page.getByRole('button', { name: 'Suchen' }).click();
    await expect(card).toBeVisible();
});
