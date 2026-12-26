import AxeBuilder from '@axe-core/playwright';
import { APIRequestContext, expect, test } from '@playwright/test';
import {
    addItem,
    createGuestMenu,
    emptyCart,
    expectNoAccessibilityViolations,
    expectToFitScreen,
    GuestMenu,
} from './guest-menu';

const TABLE_TWO = '00000000-0000-0000-0000-000000000002';

let menu: GuestMenu | undefined;

test.beforeEach(async ({ request }) => {
    menu ??= await createGuestMenu(request);
    await emptyCart(request, 'demo-table-1');
    await emptyCart(request, 'demo-table-2');
});

function today(): string {
    const now = new Date();
    const month = String(now.getMonth() + 1).padStart(2, '0');
    const day = String(now.getDate()).padStart(2, '0');
    return `${now.getFullYear()}-${month}-${day}`;
}

async function placeGuestOrder(request: APIRequestContext, table: string, productId: string) {
    await addItem(request, table, { productId, quantity: 1 });
    const headers = { Authorization: `Bearer ${table}` };
    const cart = await (await request.get('/api/order-drafts/current', { headers })).json();
    const response = await request.post('/api/orders', {
        headers,
        data: { submissionKey: crypto.randomUUID(), cartVersion: cart.version },
    });
    expect(response.status()).toBe(201);
}

async function placeServiceOrder(request: APIRequestContext, productId: string) {
    const url = `/api/service/tables/${TABLE_TWO}`;
    const added = await request.post(`${url}/draft/items`, {
        data: { productId, quantity: 1, note: '', extras: [] },
    });
    expect(added.status()).toBe(201);
    const draft = await added.json();
    const submitted = await request.post(`${url}/orders`, {
        data: {
            submissionKey: crypto.randomUUID(),
            cartVersion: draft.draft.version,
            receiptEmail: null,
        },
    });
    expect(submitted.status()).toBe(201);
}

test('manager creates, views, edits, searches and deletes reports', async ({ page, request }) => {
    await placeGuestOrder(request, 'demo-table-1', menu!.pasta);
    await placeServiceOrder(request, menu!.water);
    const date = today();
    const suffix = Date.now();
    const reportName = `Abendbericht ${suffix}`;
    const editedName = `Abendvergleich QR ${suffix}`;
    const emptyName = `Leerer Januar ${suffix}`;

    await page.goto('/');
    await page.getByRole('link', { name: 'Auswertungen' }).click();
    await expect(page).toHaveURL(/\/admin\/reports$/);
    await expect(page.getByRole('heading', { name: 'Auswertungen', level: 1 })).toBeVisible();
    await expectNoAccessibilityViolations(page);

    // Create a report for today with the QR source filter.
    await page.getByRole('button', { name: 'Neue Auswertung' }).click();
    const editor = page.getByRole('form', { name: 'Auswertung' });
    await expect(page.getByRole('heading', { name: 'Neue Auswertung' })).toBeFocused();
    await editor.getByLabel('Name', { exact: true }).fill(reportName);
    await editor.getByLabel('Von', { exact: true }).fill(date);
    await editor.getByLabel('Bis', { exact: true }).fill(date);
    await editor.getByLabel('Quelle (optional)').selectOption('QR');
    await expectNoAccessibilityViolations(page);
    await editor.getByRole('button', { name: 'Auswertung speichern' }).click();

    const card = page.getByRole('article').filter({ hasText: reportName });
    await expect(card).toBeVisible();
    await expect(page.getByRole('status')).toContainText('Auswertung gespeichert.');
    await expect(card).toContainText('Quelle: QR-Code');
    await expect(card).toContainText('Demo Manager');

    // Open the report and check its KPIs. Earlier specs may have placed more QR orders today.
    await card.getByRole('button', { name: `${reportName} anzeigen` }).click();
    const detail = page.locator('app-report-detail');
    await expect(detail.getByRole('heading', { name: reportName })).toBeFocused();
    await expect(detail).toContainText('Quelle: QR-Code');
    await expect(detail).toContainText('100 %');
    await expect(detail).toContainText('per QR-Code, 0 durch den Service');
    await expect(detail).toContainText('Durchschnitt aus');
    await expect(detail).toContainText('Keine Extras bestellt');
    await expect(detail.getByText('Keine Daten im gewählten Zeitraum.')).toHaveCount(0);
    await expectNoAccessibilityViolations(page);

    // Close the detail, edit the name and add a table filter.
    await detail.getByRole('button', { name: 'Schließen' }).click();
    await expect(detail).toHaveCount(0);
    await card.getByRole('button', { name: `${reportName} bearbeiten` }).click();
    await expect(page.getByRole('heading', { name: 'Auswertung bearbeiten' })).toBeFocused();
    await editor.getByLabel('Name', { exact: true }).fill(editedName);
    await editor.getByLabel('Tisch (optional)').fill('Tisch 1');
    await editor.getByRole('button', { name: 'Auswertung speichern' }).click();

    const editedCard = page.getByRole('article').filter({ hasText: editedName });
    await expect(editedCard).toContainText('Tisch: Tisch 1 · Quelle: QR-Code');
    await expect(page.getByRole('article').filter({ hasText: reportName })).toHaveCount(0);

    // Search by name and sort alphabetically.
    await page.getByRole('searchbox', { name: 'Name' }).fill('Abendvergleich');
    await page.getByRole('combobox', { name: 'Sortierung' }).selectOption('name,asc');
    await page.getByRole('button', { name: 'Suchen', exact: true }).click();
    await expect(editedCard).toBeVisible();

    // Clear the search again so the next report shows up.
    await page.getByRole('searchbox', { name: 'Name' }).fill('');
    await page.getByRole('button', { name: 'Suchen', exact: true }).click();
    await expect(editedCard).toBeVisible();

    // A period without orders shows no data instead of zero values.
    await page.getByRole('button', { name: 'Neue Auswertung' }).click();
    await editor.getByLabel('Name', { exact: true }).fill(emptyName);
    await editor.getByLabel('Von', { exact: true }).fill('2020-01-01');
    await editor.getByLabel('Bis', { exact: true }).fill('2020-01-31');
    await editor.getByRole('button', { name: 'Auswertung speichern' }).click();
    const emptyCard = page.getByRole('article').filter({ hasText: emptyName });
    await emptyCard.getByRole('button', { name: `${emptyName} anzeigen` }).click();
    await expect(detail).toContainText('Keine Daten im gewählten Zeitraum.');
    await expect(detail.locator('.value')).toHaveText([
        'Keine Daten',
        'Keine Daten',
        'Keine Daten',
        'Keine Daten',
        'Keine Daten',
    ]);
    await expectNoAccessibilityViolations(page);

    // Delete the empty report after confirming the dialog.
    await emptyCard.getByRole('button', { name: `${emptyName} löschen` }).click();
    const dialog = page.getByRole('dialog', { name: 'Auswertung löschen?' });
    await expect(dialog).toBeVisible();
    await dialog.getByRole('button', { name: 'Löschen' }).click();
    await expect(dialog).toBeHidden();
    await expect(page.getByRole('status')).toContainText(`„${emptyName}“ wurde gelöscht.`);
    await expect(emptyCard).toHaveCount(0);
    await expect(detail).toHaveCount(0);
});

test('manager sends a report by email and gets a clear error back', async ({ page, request }) => {
    const name = `Mail-Bericht ${Date.now()}`;
    const created = await request.post('/api/reports', {
        data: { name, fromDate: today(), untilDate: today(), filters: [] },
    });
    expect(created.status()).toBe(201);
    const report = await created.json();
    try {
        await page.goto('/admin/reports');
        const card = page.getByRole('article').filter({ hasText: name });
        await card.getByRole('button', { name: `${name} anzeigen` }).click();
        const detail = page.locator('app-report-detail');
        const sendButton = detail.getByRole('button', { name: 'Per E-Mail senden' });
        await sendButton.click();

        const dialog = page.getByRole('dialog', { name: 'Auswertung per E-Mail senden' });
        await expect(dialog).toBeVisible();
        await expect(dialog.getByLabel('E-Mail-Adresse')).toBeFocused();
        await expect(dialog.getByRole('button', { name: 'Senden' })).toBeDisabled();

        // An invalid address shows the hint and keeps sending blocked.
        await dialog.getByLabel('E-Mail-Adresse').fill('kein-posten');
        await page.keyboard.press('Tab');
        await expect(dialog).toContainText('Bitte gib eine gültige E-Mail-Adresse ein.');
        await expect(dialog.getByRole('button', { name: 'Senden' })).toBeDisabled();
        await expectNoAccessibilityViolations(page);

        // The test backend has no email service configured.
        await dialog.getByLabel('E-Mail-Adresse').fill('manager@example.com');
        await dialog.getByRole('button', { name: 'Senden' }).click();
        await expect(dialog.getByRole('alert')).toContainText(
            'Der E-Mail-Versand ist nicht eingerichtet.',
        );
        await expect(dialog).toBeVisible();
        await expect(dialog.getByLabel('E-Mail-Adresse')).toHaveValue('manager@example.com');

        // A second attempt fails the same way; the report itself stays unchanged.
        await dialog.getByRole('button', { name: 'Senden' }).click();
        await expect(dialog.getByRole('alert')).toContainText(
            'Der E-Mail-Versand ist nicht eingerichtet.',
        );

        await dialog.getByRole('button', { name: 'Abbrechen' }).click();
        await expect(dialog).toBeHidden();
        await expect(sendButton).toBeFocused();
        await expect(detail).toContainText(name);
        await expectNoAccessibilityViolations(page);
    } finally {
        await request.delete(`/api/reports/${report.id}`);
    }
});

test('reports list, detail and editor fit phones, tablets and desktops', async ({ page, request }) => {
    const date = today();
    const name = `Layout-Test ${Date.now()} mit sehr langem Namen`;
    const created = await request.post('/api/reports', {
        data: {
            name,
            fromDate: date,
            untilDate: date,
            filters: [{ field: 'TABLE', value: 'Tisch 1' }],
        },
    });
    expect(created.status()).toBe(201);
    const report = await created.json();
    try {
        await page.goto('/admin/reports');
        const card = page.getByRole('article').filter({ hasText: name });
        await expect(card).toBeVisible();

        for (const size of [
            { width: 1280, height: 800 },
            { width: 1024, height: 768 },
            { width: 768, height: 1024 },
            { width: 390, height: 844 },
            { width: 360, height: 740 },
            { width: 320, height: 640 },
        ]) {
            await page.setViewportSize(size);
            await expectToFitScreen(page);
        }

        const smallTargets = () =>
            page.evaluate(
                () =>
                    [...document.querySelectorAll('main button')].filter((button) => {
                        const height = button.getBoundingClientRect().height;
                        return height > 0 && height < 44;
                    }).length,
            );
        expect(await smallTargets()).toBe(0);

        // Detail and editor are usable and readable on a phone.
        await page.setViewportSize({ width: 390, height: 844 });
        await card.getByRole('button', { name: `${name} anzeigen` }).click();
        const detail = page.locator('app-report-detail');
        await expect(detail).toBeVisible();
        await expect(detail.getByRole('heading', { name })).toBeFocused();
        await expectToFitScreen(page);
        expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);
        expect(await smallTargets()).toBe(0);

        // The send dialog fits every screen size and keeps its controls reachable.
        await detail.getByRole('button', { name: 'Per E-Mail senden' }).click();
        const sendDialog = page.getByRole('dialog', { name: 'Auswertung per E-Mail senden' });
        await expect(sendDialog).toBeVisible();
        await expect(sendDialog.getByLabel('E-Mail-Adresse')).toBeFocused();
        await expect(sendDialog).toContainText(name);
        await expectToFitScreen(page);
        expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);
        expect(await smallTargets()).toBe(0);
        for (const size of [
            { width: 1280, height: 800 },
            { width: 1024, height: 768 },
            { width: 768, height: 1024 },
            { width: 390, height: 844 },
            { width: 360, height: 740 },
            { width: 320, height: 640 },
        ]) {
            await page.setViewportSize(size);
            await expectToFitScreen(page);
        }
        await sendDialog.getByRole('button', { name: 'Abbrechen' }).click();
        await expect(sendDialog).toBeHidden();
        await page.setViewportSize({ width: 390, height: 844 });

        await detail.getByRole('button', { name: 'Schließen' }).click();
        await page.getByRole('button', { name: 'Neue Auswertung' }).click();
        const editor = page.getByRole('form', { name: 'Auswertung' });
        await expect(editor).toBeVisible();
        await expect(page.getByRole('heading', { name: 'Neue Auswertung' })).toBeFocused();
        await expectToFitScreen(page);
        expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);
        expect(await smallTargets()).toBe(0);
    } finally {
        await request.delete(`/api/reports/${report.id}`);
    }
});

test('service staff cannot open the reports page', async ({ browser, baseURL }) => {
    const serviceContext = await browser.newContext({
        baseURL,
        storageState: { cookies: [], origins: [] },
        extraHTTPHeaders: {},
    });
    const guestContext = await browser.newContext({
        baseURL,
        storageState: { cookies: [], origins: [] },
        extraHTTPHeaders: {},
    });
    try {
        const service = await serviceContext.newPage();
        await service.goto('/login');
        await service.getByLabel('E-Mail-Adresse', { exact: true }).fill('service@gig.local');
        await service.getByLabel('Passwort', { exact: true }).fill('gig-demo');
        await service.getByRole('button', { name: 'Anmelden', exact: true }).click();
        await expect(service).toHaveURL(/\/no-access$/);
        await expect(service.getByRole('link', { name: 'Auswertungen', exact: true })).toHaveCount(0);

        await service.goto('/admin/reports');
        await expect(service).toHaveURL(/\/no-access$/);
        expect((await service.request.get('/api/reports')).status()).toBe(403);
        expect((await guestContext.request.get('/api/reports')).status()).toBe(401);
    } finally {
        await serviceContext.close();
        await guestContext.close();
    }
});
