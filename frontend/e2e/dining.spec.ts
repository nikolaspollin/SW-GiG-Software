import { expect, test, type APIRequestContext } from '@playwright/test';
import { randomUUID } from 'node:crypto';
import { expectNoAccessibilityViolations, expectToFitAllScreens } from './screen-checks';

// Creates a room with one table through the API, because the floor page has its own test.
async function createTable(
    request: APIRequestContext,
    roomName: string,
    label: string,
    capacity: number,
) {
    const room = await request.post('/api/rooms', {
        data: { name: roomName, description: null, active: true },
    });
    expect(room.status()).toBe(201);
    const roomId = (await room.json()).id as string;
    const table = await request.post(`/api/rooms/${roomId}/tables`, {
        data: { label, capacity, active: true },
    });
    expect(table.status()).toBe(201);
    return { roomId, tableId: (await table.json()).id as string };
}

test('manager sees the codes of all visits, renews and revokes one', async ({ page, request }) => {
    // Unique, so the test also passes on a server that still has data from an earlier run.
    const room = `Galerie ${randomUUID().slice(0, 8)}`;
    const { tableId } = await createTable(request, room, 'G1', 4);
    const session = await request.post('/api/dining-sessions', {
        data: { tableId, guestCount: 2 },
    });
    expect(session.status()).toBe(201);
    await page.goto('/');
    await page.getByRole('link', { name: 'QR-Codes' }).click();
    await expect(page.getByRole('heading', { name: 'QR-Codes der Besuche' })).toBeVisible();
    // Codes come from opening a session, so there is nothing to create here.
    await expect(page.getByRole('button', { name: 'Neuer QR-Code' })).toHaveCount(0);
    await expectNoAccessibilityViolations(page);

    const card = page.getByRole('article').filter({ hasText: `G1 · ${room}` });
    await card.getByRole('button', { name: 'QR-Code anzeigen: G1' }).click();
    const image = card.getByRole('img', { name: `QR-Code für G1 in ${room}` });
    // The browser really decoded the PNG from the backend.
    await expect.poll(() => image.evaluate((img: HTMLImageElement) => img.naturalWidth)).toBe(320);
    const firstLink = await card.getByRole('link', { name: 'Link für Gäste' }).getAttribute('href');
    expect(firstLink).toMatch(/\/menu#access=[A-Za-z0-9_-]{43}$/);
    await expectNoAccessibilityViolations(page);

    // Renewing gives a new link.
    await card.getByRole('button', { name: 'QR-Code von G1 erneuern' }).click();
    const rotateDialog = page.getByRole('dialog', { name: 'QR-Code erneuern?' });
    await expectNoAccessibilityViolations(page);
    await rotateDialog.getByRole('button', { name: 'Erneuern' }).click();
    await expect(page.locator('main > [role="status"]')).toHaveText(
        'Der QR-Code von G1 wurde erneuert.',
    );
    const secondLink = await card
        .getByRole('link', { name: 'Link für Gäste' })
        .getAttribute('href');
    expect(secondLink).not.toBe(firstLink);

    // Revoke the current code; both old codes now appear among the invalid ones.
    await card.getByRole('button', { name: 'QR-Code von G1 widerrufen' }).click();
    await page
        .getByRole('dialog', { name: 'QR-Code widerrufen?' })
        .getByRole('button', { name: 'Widerrufen' })
        .click();
    await expect(page.locator('main > [role="status"]')).toHaveText(
        'Der QR-Code von G1 wurde widerrufen.',
    );
    await expect(card).toHaveCount(0);
    await page.locator('#token-filter-active').selectOption('false');
    await page.getByRole('button', { name: 'Suchen' }).click();
    await expect(page.getByRole('article').filter({ hasText: `G1 · ${room}` })).toHaveCount(2);

    await expectToFitAllScreens(page);
});

test('service seats guests, shows them their QR code and closes the visit', async ({
    browser,
    request,
}) => {
    const room = `Lounge ${randomUUID().slice(0, 8)}`;
    const { roomId, tableId } = await createTable(request, room, 'L1', 4);

    // Service staff sign in on their own; the fixed test CSRF header of the manager must not be sent.
    const context = await browser.newContext({
        storageState: { cookies: [], origins: [] },
        extraHTTPHeaders: {},
    });
    const page = await context.newPage();
    await page.goto('/login');
    await page.getByLabel('E-Mail-Adresse', { exact: true }).fill('service@gig.local');
    await page.getByLabel('Passwort', { exact: true }).fill('gig-demo');
    await page.getByRole('button', { name: 'Anmelden', exact: true }).click();
    await expect(page.getByRole('button', { name: 'Abmelden', exact: true })).toBeVisible();
    await page.getByRole('link', { name: 'Sitzungen' }).click();
    await expect(page.getByRole('heading', { name: 'Tischsitzungen' })).toBeVisible();
    await expect(page.getByRole('link', { name: 'QR-Codes' })).toHaveCount(0);
    await expectNoAccessibilityViolations(page);

    // Seat three guests at L1.
    const editor = page.getByRole('form', { name: 'Sitzungsdaten' });
    await page.getByRole('button', { name: 'Gäste platzieren' }).click();
    await expect(page.getByRole('heading', { name: 'Gäste platzieren' })).toBeFocused();
    await editor.getByLabel('Tisch').selectOption({ label: `L1 – ${room} (4 Plätze)` });
    await editor.getByLabel('Gäste').fill('5');
    await expect(editor).toContainText('Gib 1 bis 4 Gäste ein.');
    await editor.getByLabel('Gäste').fill('3');
    await expectNoAccessibilityViolations(page);
    await editor.getByRole('button', { name: 'Sitzung eröffnen' }).click();
    await expect(page.locator('main > [role="status"]')).toHaveText(
        'Sitzung eröffnet. Zeige den Gästen jetzt ihren QR-Code.',
    );
    const card = page.getByRole('article').filter({ hasText: `L1 · ${room}` });
    await expect(card).toContainText('3 von 4 Plätzen');

    // The new visit's code is shown at once; service staff may load the image too.
    const image = card.getByRole('img', { name: `QR-Code für L1 in ${room}` });
    await expect.poll(() => image.evaluate((img: HTMLImageElement) => img.naturalWidth)).toBe(320);
    const firstLink = await card.getByRole('link', { name: 'Link für Gäste' }).getAttribute('href');
    await expectNoAccessibilityViolations(page);
    await card.getByRole('button', { name: 'Neuer QR-Code für L1' }).click();
    await expect(page.locator('main > [role="status"]')).toContainText(
        'Der bisherige gilt nicht mehr.',
    );
    await expect(card.getByRole('link', { name: 'Link für Gäste' })).not.toHaveAttribute(
        'href',
        firstLink!,
    );

    // The manager renews the code on another device; this page follows without a manual reload.
    const secondLink = await card
        .getByRole('link', { name: 'Link für Gäste' })
        .getAttribute('href');
    const codes = await request.get(`/api/access-tokens?roomId=${roomId}&active=true`);
    const codeId = (await codes.json()).content[0].id as string;
    expect((await request.post(`/api/access-tokens/${codeId}/rotation`)).status()).toBe(201);
    await expect(card.getByRole('link', { name: 'Link für Gäste' })).not.toHaveAttribute(
        'href',
        secondLink!,
        { timeout: 15_000 },
    );
    await card.getByRole('button', { name: 'QR-Code ausblenden: L1' }).click();
    await expect(image).toHaveCount(0);

    // Scanning the code opens the menu without a login and keeps the token for ordering.
    const guestContext = await browser.newContext({
        storageState: { cookies: [], origins: [] },
        extraHTTPHeaders: {},
    });
    const guestPage = await guestContext.newPage();
    const guestLink = new URL(firstLink!);
    await guestPage.goto(guestLink.pathname + guestLink.hash);
    await expect(guestPage).toHaveTitle('Speisekarte | GIG');
    await expect(guestPage).toHaveURL(/\/menu$/);
    expect(await guestPage.evaluate(() => sessionStorage.getItem('gig.guest-access'))).toBe(
        guestLink.hash.replace('#access=', ''),
    );
    await guestContext.close();

    // The table is taken now.
    await page.getByRole('button', { name: 'Gäste platzieren' }).click();
    await editor.getByLabel('Tisch').selectOption({ label: `L1 – ${room} (4 Plätze)` });
    await editor.getByRole('button', { name: 'Sitzung eröffnen' }).click();
    await expect(page.getByRole('alert')).toHaveText('Am Tisch läuft schon eine Sitzung.');
    await editor.getByRole('button', { name: 'Schließen' }).click();

    // While guests sit there, the manager cannot retire the table.
    const retire = await request.delete(`/api/rooms/${roomId}/tables/${tableId}`);
    expect(retire.status()).toBe(409);

    // One more guest arrives, then the visit ends.
    await card.getByRole('button', { name: 'Gäste ändern: L1' }).click();
    await editor.getByLabel('Gäste').fill('4');
    await editor.getByRole('button', { name: 'Gäste speichern' }).click();
    await expect(card).toContainText('4 von 4 Plätzen');

    await card.getByRole('button', { name: 'Sitzung an L1 schließen' }).click();
    const dialog = page.getByRole('dialog', { name: 'Sitzung schließen?' });
    await expectNoAccessibilityViolations(page);
    await dialog.getByRole('button', { name: 'Schließen' }).click();
    await expect(page.locator('main > [role="status"]')).toHaveText(
        'Die Sitzung an L1 wurde geschlossen. Du findest sie unter Status „Geschlossen“.',
    );
    await expect(card).toHaveCount(0);

    await page.locator('#session-filter-status').selectOption('CLOSED');
    await page.getByRole('button', { name: 'Suchen' }).click();
    await expect(page.getByRole('article').filter({ hasText: `L1 · ${room}` })).toContainText(
        'Geschlossen',
    );

    await expectToFitAllScreens(page);
    await context.close();
});

test('sessions and codes stay usable on every screen size with a long room name', async ({
    page,
    request,
}) => {
    const room = `Wintergarten mit Blick auf den Fluss und die Altstadt ${randomUUID().slice(0, 8)}`;
    const { tableId } = await createTable(request, room, 'W1', 4);
    const session = await request.post('/api/dining-sessions', {
        data: { tableId, guestCount: 2 },
    });
    expect(session.status()).toBe(201);

    await page.goto('/sessions');
    await page.getByRole('button', { name: 'QR-Code anzeigen: W1' }).click();
    await expect(page.getByRole('img', { name: `QR-Code für W1 in ${room}` })).toBeVisible();
    await page.getByRole('button', { name: 'Gäste platzieren' }).click();
    await expect(page.getByRole('form', { name: 'Sitzungsdaten' })).toBeVisible();
    await expectToFitAllScreens(page);

    await page.goto('/admin/qr-codes');
    await page.getByRole('button', { name: 'QR-Code anzeigen: W1' }).click();
    await expect(page.getByRole('img', { name: `QR-Code für W1 in ${room}` })).toBeVisible();
    await expectToFitAllScreens(page);
});
