import AxeBuilder from '@axe-core/playwright';
import { expect, test } from '@playwright/test';

test('manages a station and its rules against the real API', async ({ page, request }) => {
    const category = await request.post('/api/categories', {
        data: {
            displayName: 'Alkoholfreie Getränke',
            internalName: 'station-drinks',
            lifecycleStatus: 'ACTIVE',
        },
    });
    expect(category.ok()).toBe(true);
    const drink = await request.post('/api/products', {
        data: {
            name: 'Apfelschorle',
            categoryId: (await category.json()).id,
            price: 3.5,
            lifecycleStatus: 'ACTIVE',
            available: true,
        },
    });
    expect(drink.ok()).toBe(true);
    const productId = (await drink.json()).id;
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
    await expect(page.getByLabel('Gilt für')).toHaveValue('CATEGORY');
    await page
        .getByLabel('Kategorie', { exact: true })
        .selectOption({ label: 'Alkoholfreie Getränke (station-drinks)' });
    await saveRule.click();
    const categoryRule = page
        .getByRole('listitem')
        .filter({ hasText: 'Kategorie Alkoholfreie Getränke' });
    await expect(categoryRule).toBeVisible();

    const scope = page.getByLabel('Gilt für');
    const product = page.getByLabel('Produkt', { exact: true });
    await scope.selectOption('PRODUCT');
    await product.selectOption({ label: 'Apfelschorle (Alkoholfreie Getränke)' });
    await saveRule.click();
    const rule = page.getByRole('listitem').filter({ hasText: 'Apfelschorle' });
    await expect(rule).toBeVisible();
    await scope.selectOption('PRODUCT');
    await product.selectOption(productId);
    await saveRule.click();
    await expect(page.getByRole('alert')).toContainText('bereits eine Zuordnung');
    await expect(product).toHaveValue(productId);

    await page.getByLabel('Neue Bestellungen annehmen').uncheck();
    await page.getByRole('button', { name: 'Station speichern' }).click();
    await expect(card).toContainText('Geschlossen');
    await page.reload();
    const target = page.getByRole('combobox', { name: 'Zuordnung', exact: true });
    await target.selectOption({ label: 'Apfelschorle (Alkoholfreie Getränke)' });
    await page.getByRole('button', { name: 'Suchen' }).click();
    await expect(card).toBeVisible();
    await card.getByRole('button', { name: 'Station Schänke Gastraum bearbeiten' }).click();
    await expect(categoryRule).toBeVisible();
    await expect(rule).toBeVisible();
    await rule.getByRole('button', { name: /bearbeiten/ }).click();
    await expect(product).toHaveValue(productId);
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
    await expect(card).toHaveCount(0);
    await target.selectOption('');
    await page.getByRole('button', { name: 'Suchen' }).click();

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

test('kitchen staff can pause only their own station', async ({ page, request }) => {
    const other = await request.post('/api/preparation-stations', {
        data: { name: 'Grill', type: 'KITCHEN', active: true, acceptingOrders: true, capacity: 1 },
    });
    expect(other.ok()).toBe(true);
    await page.goto('/admin/preparation-stations');
    await page.getByRole('button', { name: 'Neue Station' }).click();
    await page.getByLabel('Name der Station').fill('Pasta');
    await page.getByLabel('Demo Kitchen').check();
    await page.getByRole('button', { name: 'Station speichern' }).click();
    await expect(page.getByRole('status')).toContainText('gespeichert');

    await page.context().clearCookies();
    await page.context().setExtraHTTPHeaders({});
    await page.goto('/login?returnUrl=%2Fpreparation-tickets');
    await page.getByLabel('E-Mail-Adresse').fill('kitchen@gig.local');
    await page.getByLabel('Passwort').fill('gig-demo');
    await page.getByRole('button', { name: 'Anmelden' }).click();
    await page.setViewportSize({ width: 390, height: 844 });
    await page.getByRole('button', { name: 'Pasta', exact: true }).click();
    const capacity = page.getByRole('spinbutton', { name: 'Kapazität' });
    await capacity.fill('3');
    await page.getByLabel('Neue Bestellungen annehmen').uncheck();
    await page.waitForResponse('**/api/preparation-tickets/open?*');
    await page.getByRole('button', { name: 'Änderungen speichern' }).click();
    await expect(page.getByText('Pausiert', { exact: true })).toBeVisible();
    await expect(page.getByLabel('Auslastung').locator('dd')).toHaveText(['0', '0', '3', '0']);
    expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);

    await page.getByRole('button', { name: 'Grill', exact: true }).click();
    await expect(page.getByRole('heading', { name: 'Grill' })).toBeVisible();
    await expect(capacity).toHaveCount(0);
});
