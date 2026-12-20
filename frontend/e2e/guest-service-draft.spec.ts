import { expect, test } from '@playwright/test';
import {
    addItem,
    createGuestMenu,
    emptyCart,
    expectNoAccessibilityViolations,
    expectToFitScreen,
    GuestMenu,
} from './guest-menu';

let menu: GuestMenu | undefined;

test.beforeEach(async ({ request }) => {
    menu ??= await createGuestMenu(request);
    await emptyCart(request, 'demo-table-1');
    await emptyCart(request, 'demo-table-2');
});

test('service takes an order for a table and its guests see it', async ({
    page,
    browser,
    baseURL,
}) => {
    await page.goto('/service/tables');
    await expect(page.getByRole('link', { name: /Tisch 1/ })).toContainText('Kein Entwurf');
    await expectNoAccessibilityViolations(page);
    await page.getByRole('link', { name: /Tisch 1/ }).click();
    await expect(page.getByRole('heading', { name: 'Tisch 1' })).toBeVisible();

    // Other specs create products as well, so there can be more than one Pasta.
    await page.getByLabel('Produktname').fill('pasta');
    await page.getByRole('button', { name: 'Suchen' }).click();
    const add = page.getByRole('button', { name: 'Pasta hinzufügen', exact: true }).first();
    await add.click();
    await page.getByRole('button', { name: 'Abbrechen' }).click();
    await expect(add).toBeFocused();
    await add.click();
    await page.getByLabel('Portionen').fill('2');
    await page.getByLabel('Notiz').fill('Ohne Salz');
    await expectNoAccessibilityViolations(page);
    await page.getByRole('button', { name: 'Position speichern' }).click();
    await expect(page.getByRole('status')).toContainText('noch nichts bestellt');
    await expect(page.getByText(/Summe:\s*25,00/)).toBeVisible();

    const guestContext = await browser.newContext({ baseURL });
    try {
        const guest = await guestContext.newPage();
        await guest.goto('/cart#access=demo-table-1');
        await expect(guest.getByText('Note: Ohne Salz')).toBeVisible();
        await expect(guest.getByText('Total: €25.00')).toBeVisible();
    } finally {
        await guestContext.close();
    }

    await page.getByRole('button', { name: 'Pasta bearbeiten', exact: true }).click();
    await page.getByLabel('Portionen').fill('3');
    await page.getByRole('button', { name: 'Position speichern' }).click();
    await expect(page.getByText(/Summe:\s*37,50/)).toBeVisible();
    await page.getByRole('button', { name: 'Pasta entfernen', exact: true }).click();
    await expect(page.getByText('Noch keine Positionen.')).toBeVisible();
});

test('service searches drafts by table and date on a phone', async ({ page, request }) => {
    await addItem(request, 'demo-table-2', { productId: menu!.water, quantity: 1 });
    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto('/service/tables');
    const tables = page.getByRole('main').getByRole('listitem');
    await expect(tables).toHaveCount(2);

    await page.getByLabel('Nur mit Entwurf').check();
    await page.getByRole('button', { name: 'Suchen' }).click();
    await expect(tables).toHaveCount(1);
    await expect(tables).toContainText('1 Portion im Entwurf');

    await page.getByLabel('Entwurf geändert am').fill('2020-01-01');
    await page.getByRole('button', { name: 'Suchen' }).click();
    await expect(page.getByText('Keine passenden Tische gefunden.')).toBeVisible();

    await page.getByLabel('Entwurf geändert am').fill('');
    await page.getByLabel('Tisch', { exact: true }).fill('Tisch 2');
    await page.getByRole('button', { name: 'Suchen' }).click();
    await expect(tables).toHaveCount(1);
    await expectNoAccessibilityViolations(page);
    await expectToFitScreen(page);

    await tables.getByRole('link').click();
    await expect(page.getByText('1 × Mineralwasser')).toBeVisible();
    await expectNoAccessibilityViolations(page);
    await expectToFitScreen(page);
});
