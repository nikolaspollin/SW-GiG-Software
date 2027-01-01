import { expect, test } from '@playwright/test';
import { createServer } from 'node:http';
import {
    addItem,
    archiveGuestMenu,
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

test.afterAll(async ({ request }) => {
    await archiveGuestMenu(request, menu);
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
    // The table's earlier orders can list the same item, but only the draft has it as a heading.
    await expect(page.getByRole('heading', { name: '1 × Mineralwasser' })).toBeVisible();
    await expectNoAccessibilityViolations(page);
    await expectToFitScreen(page);
});

test('service orders for a table, a failed confirmation keeps the order and guests see it', async ({
    page,
    browser,
    baseURL,
    request,
}) => {
    await addItem(request, 'demo-table-1', { productId: menu!.pasta, quantity: 2 });
    await addItem(request, 'demo-table-1', { productId: menu!.water, quantity: 1 });
    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto('/service/tables');
    await page.getByRole('link', { name: /Tisch 1/ }).click();

    const submit = page.getByRole('button', { name: 'Bestellung abschicken' });
    await page.getByLabel('Bestätigung per E-Mail senden').check();
    await expect(submit).toBeDisabled();
    await page.getByLabel('E-Mail-Adresse des Gastes').fill('guest@example.com');
    await expectNoAccessibilityViolations(page);
    await expectToFitScreen(page);
    await submit.click();

    await expect(page.getByRole('status')).toContainText('Bestellung abgeschickt');
    await expect(page.getByRole('heading', { name: 'Tisch 1' })).toBeFocused();
    await expect(page.getByText('Noch keine Positionen.')).toBeVisible();
    // The test backend has no email service configured.
    const newest = page.locator('app-table-orders article').first();
    await expect(newest).toContainText('2 × Pasta');
    await expect(newest).toContainText('konnte nicht gesendet werden');
    await expectNoAccessibilityViolations(page);
    await expectToFitScreen(page);

    const guestContext = await browser.newContext({ baseURL });
    try {
        const guest = await guestContext.newPage();
        await guest.goto('/cart#access=demo-table-1');
        await guest.getByRole('link', { name: 'Orders of your table' }).click();
        const order = guest.getByRole('article').first();
        await expect(order).toContainText('Taken by our staff');
        await expect(order).toContainText('2 × Pasta');
        await expect(order).toContainText('1 × Mineralwasser');
        await expect(guest.getByText('guest@example.com')).toHaveCount(0);
        await expectNoAccessibilityViolations(guest);
        await order.getByRole('link').click();
        await expect(guest.getByRole('heading', { name: 'Your order', level: 1 })).toBeVisible();
        await expect(guest.getByRole('heading', { name: 'Orders of your table' })).toHaveCount(0);
        await expect(guest.getByText('Total: €28.20')).toBeVisible();
    } finally {
        await guestContext.close();
    }
});

test('service corrects an order and finds the correction again', async ({ page, request }) => {
    await addItem(request, 'demo-table-1', { productId: menu!.pasta, quantity: 1 });
    await addItem(request, 'demo-table-1', { productId: menu!.water, quantity: 1 });
    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto('/service/tables');
    await page.getByRole('link', { name: /Tisch 1/ }).click();
    await page.getByRole('button', { name: 'Bestellung abschicken' }).click();
    await expect(page.getByRole('status')).toContainText('Bestellung abgeschickt');

    const order = page.locator('app-table-orders article').first();
    // The list still starts with an earlier order until it was loaded again.
    await expect(order).toContainText('15,70');
    await order.getByRole('button', { name: 'Bestellung korrigieren' }).click();
    const quantity = order.getByRole('group', { name: 'Pasta' }).getByLabel('Menge');
    await quantity.fill('100');
    await quantity.blur();
    await expect(quantity).toHaveAccessibleDescription(/ganze Zahl von 0 bis 99/);
    await expectNoAccessibilityViolations(page);
    await quantity.fill('2');
    await order.getByLabel('Grund').fill('Eine Portion mehr');
    await expectNoAccessibilityViolations(page);
    await expectToFitScreen(page);
    await order.getByRole('button', { name: 'Korrektur speichern' }).click();
    await expect(page.getByText('Korrektur: Übernommen.')).toBeVisible();
    await expect(order).toContainText('2 × Pasta');
    await expect(order).toContainText('28,20');
    await expectNoAccessibilityViolations(page);
    await expectToFitScreen(page);

    await page.getByRole('link', { name: 'Korrekturen' }).click();
    await page.getByLabel('Status').selectOption('APPLIED');
    await page.getByRole('button', { name: 'Suchen' }).click();
    const found = page.getByRole('main').getByRole('article').first();
    await expect(found).toContainText('Grund: Eine Portion mehr');
    await expectNoAccessibilityViolations(page);
    await expectToFitScreen(page);
    await found.getByRole('link', { name: 'Tisch 1' }).click();
    await expect(page.getByRole('heading', { name: 'Tisch 1' })).toBeVisible();
});

test('service clarifies a note without the AI and with its suggestion', async ({
    page,
    request,
}) => {
    await addItem(request, 'demo-table-1', {
        productId: menu!.pasta,
        quantity: 1,
        note: 'Nicht so scharf',
    });
    await page.setViewportSize({ width: 320, height: 844 });
    await page.goto('/service/tables');
    await page.getByRole('link', { name: /Tisch 1/ }).click();
    await page.getByRole('button', { name: 'Bestellung abschicken' }).click();
    await expect(page.getByRole('status')).toContainText('Bestellung abgeschickt');

    const order = page.locator('app-table-orders article').first();
    await order.getByRole('button', { name: 'Rückfrage stellen' }).click();
    const question = order.getByLabel('Frage an den Gast');
    // Nothing listens on the AI port of playwright.config.ts yet.
    await order.getByRole('button', { name: 'Frage von KI vorschlagen' }).click();
    await expect(order.getByText('kein KI-Vorschlag möglich')).toBeVisible();
    await question.fill('Wie scharf?');
    await expectNoAccessibilityViolations(page);
    await expectToFitScreen(page);
    await order.getByRole('button', { name: 'Entwurf speichern' }).click();
    await expect(order.getByText('Rückfrage als Entwurf gespeichert.')).toBeVisible();
    await expect(order).toContainText('Frage: Wie scharf?');

    const ai = createServer((_, response) => {
        response.setHeader('Content-Type', 'application/json');
        response.end('{"choices":[{"message":{"content":"Meinen Sie ganz ohne Chili?"}}]}');
    });
    await new Promise<void>((resolve) => ai.listen(18081, '127.0.0.1', resolve));
    try {
        await order.getByRole('button', { name: 'Rückfrage bearbeiten' }).click();
        await order.getByRole('button', { name: 'Frage von KI vorschlagen' }).click();
        await expect(question).toHaveValue('Meinen Sie ganz ohne Chili?');
    } finally {
        ai.closeAllConnections();
        ai.close();
    }
    await order.getByRole('button', { name: 'Entwurf speichern' }).click();
    await expect(order).toContainText('Frage: Meinen Sie ganz ohne Chili?');
    await expectNoAccessibilityViolations(page);
    await expectToFitScreen(page);
    await order.getByRole('button', { name: 'Freigeben und senden' }).click();
    await expect(order.getByText('Rückfrage gesendet.')).toBeVisible();
    await expect(order).toContainText('Freigegeben von');
    await expect(order.getByRole('button', { name: 'Rückfrage bearbeiten' })).toHaveCount(0);

    await page.getByRole('link', { name: 'Rückfragen' }).click();
    await page.getByLabel('Status').selectOption('SENT');
    await page.getByRole('button', { name: 'Suchen' }).click();
    const found = page.getByRole('main').getByRole('article').first();
    await expect(found).toContainText('Meinen Sie ganz ohne Chili?');
    await expectNoAccessibilityViolations(page);
    await expectToFitScreen(page);
});

test('a guest replies to a question and staff correct the order', async ({
    page,
    request,
    browser,
    baseURL,
}) => {
    await addItem(request, 'demo-table-1', {
        productId: menu!.pasta,
        quantity: 1,
        note: 'Nicht so scharf',
    });
    await page.goto('/service/tables');
    await page.getByRole('link', { name: /Tisch 1/ }).click();
    await page.getByRole('button', { name: 'Bestellung abschicken' }).click();
    await expect(page.getByRole('status')).toContainText('Bestellung abgeschickt');
    const order = page.locator('app-table-orders article').first();
    await order.getByRole('button', { name: 'Rückfrage stellen' }).click();
    await order.getByLabel('Frage an den Gast').fill('Ganz ohne Chili?');
    await order.getByRole('button', { name: 'Entwurf speichern' }).click();
    await order.getByRole('button', { name: 'Freigeben und senden' }).click();
    await expect(order.getByText('Rückfrage gesendet.')).toBeVisible();

    const guestContext = await browser.newContext({
        baseURL,
        viewport: { width: 320, height: 844 },
        storageState: { cookies: [], origins: [] },
        extraHTTPHeaders: {},
    });
    try {
        const guest = await guestContext.newPage();
        await guest.goto('/cart#access=demo-table-1');
        await guest.getByRole('link', { name: 'Orders of your table' }).click();
        const newest = guest.getByRole('article').first();
        await expect(newest).toContainText('Status: In progress');
        await expect(newest).toContainText('1 question from our staff');
        await expectNoAccessibilityViolations(guest);
        await newest.getByRole('link').click();

        const question = guest.locator('app-question-reply');
        await expect(question).toContainText('Ganz ohne Chili?');
        await question.getByLabel('Your reply').fill('A little is fine');
        await expectNoAccessibilityViolations(guest);
        await expectToFitScreen(guest);
        await question.getByRole('button', { name: 'Send reply' }).click();
        await expect(question).toContainText('Your reply: A little is fine');
        await question.getByRole('button', { name: 'Edit reply' }).click();
        await question.getByLabel('Your reply').fill('No chili at all');
        await question.getByRole('button', { name: 'Send reply' }).click();
        await expect(question).toContainText('Your reply: No chili at all');
        await expectNoAccessibilityViolations(guest);

        await page.reload();
        await expect(order).toContainText('Antwort: No chili at all');
        await expect(order.getByRole('listitem').first()).toContainText('1 × Pasta');
        await expectNoAccessibilityViolations(page);
        await order.getByRole('button', { name: 'Antwort bestätigen' }).click();
        await expect(order.getByText('Antwort bestätigt.')).toBeVisible();
        await order.getByRole('button', { name: 'Bestellung korrigieren' }).click();
        await order.getByLabel('Notiz').fill('Ohne Chili');
        await order.getByLabel('Grund').fill('Antwort des Gastes');
        await order.getByRole('button', { name: 'Korrektur speichern' }).click();
        await expect(page.getByText('Korrektur: Übernommen.')).toBeVisible();

        await expect(guest.getByRole('heading', { name: 'Corrections' })).toHaveCount(0);
        await guest.getByRole('button', { name: 'Refresh order' }).click();
        await expect(question).toContainText('Confirmed by our staff');
        await expect(guest.getByText('Pasta: 1 ×, note: Ohne Chili')).toBeVisible();
        await expect(guest.getByText('Note: Ohne Chili', { exact: true })).toBeVisible();
        await expect(guest.getByText('Antwort des Gastes')).toHaveCount(0);
        await expectNoAccessibilityViolations(guest);
        await expectToFitScreen(guest);
    } finally {
        await guestContext.close();
    }
});

test('the assigned kitchen approves a correction of a started order', async ({
    page,
    request,
    browser,
    baseURL,
}) => {
    const staff = await (await request.get('/api/preparation-stations/staff')).json();
    const cook = staff.find((person: { email: string }) => person.email === 'kitchen@gig.local');
    const assigned = await request.put(`/api/preparation-stations/${menu!.kitchen.id}`, {
        data: {
            name: menu!.kitchen.name,
            type: 'KITCHEN',
            active: true,
            acceptingOrders: true,
            capacity: 4,
            staffIds: [cook.id],
        },
    });
    expect(assigned.ok()).toBe(true);
    await addItem(request, 'demo-table-2', {
        productId: menu!.pasta,
        quantity: 1,
        note: 'Extra scharf',
    });
    await page.goto('/service/tables');
    await page.getByRole('link', { name: /Tisch 2/ }).click();
    await page.getByRole('button', { name: 'Bestellung abschicken' }).click();
    await expect(page.getByRole('status')).toContainText('Bestellung abgeschickt');

    const kitchenContext = await browser.newContext({
        baseURL,
        storageState: { cookies: [], origins: [] },
        extraHTTPHeaders: {},
    });
    try {
        const kitchen = await kitchenContext.newPage();
        await kitchen.goto('/login?returnUrl=%2Fpreparation-tickets');
        await kitchen.getByLabel('E-Mail-Adresse').fill('kitchen@gig.local');
        await kitchen.getByLabel('Passwort').fill('gig-demo');
        await kitchen.getByRole('button', { name: 'Anmelden' }).click();
        const station = kitchen.getByRole('button', { name: menu!.kitchen.name });
        const heading = kitchen.getByRole('heading', { name: menu!.kitchen.name });
        await expect(station.or(heading).first()).toBeVisible();
        if (await station.isVisible()) await station.click();
        const ticket = kitchen.getByRole('article').filter({ hasText: 'Extra scharf' });
        await ticket.getByRole('button', { name: 'Starten' }).click();
        await expect(ticket.getByRole('button', { name: 'Fertig melden' })).toBeEnabled();

        const order = page.locator('app-table-orders article').first();
        await order.getByRole('button', { name: 'Bestellung korrigieren' }).click();
        await order.getByRole('group', { name: 'Pasta' }).getByLabel('Menge').fill('2');
        await order.getByLabel('Grund').fill('Eine Portion mehr');
        await order.getByRole('button', { name: 'Korrektur speichern' }).click();
        await expect(page.getByText('Korrektur: Wartet auf Freigabe.')).toBeVisible();

        await expect(ticket).toContainText('Pasta: 1 × → 2 ×');
        await ticket.getByRole('button', { name: 'Korrektur freigeben' }).click();
        await expect(ticket).toContainText('2 × Pasta');
        await expect(ticket.getByText('Korrektur freigeben')).toHaveCount(0);

        await page.reload();
        await expect(order).toContainText('Übernommen');
        await expect(order).toContainText('25,00');
    } finally {
        await kitchenContext.close();
    }
});
