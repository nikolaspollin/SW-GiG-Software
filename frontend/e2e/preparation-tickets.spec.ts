import AxeBuilder from '@axe-core/playwright';
import { expect, test } from '@playwright/test';

test('a paused kitchen keeps its tickets through a lost connection', async ({ page }) => {
    const station = {
        id: 'kitchen',
        name: 'Hauptküche',
        type: 'KITCHEN',
        active: true,
        acceptingOrders: false,
        capacity: 4,
        canPrepare: true,
    };
    const ticket = {
        id: 'ticket',
        tableName: '5',
        status: 'QUEUED',
        submittedAt: '2026-12-13T12:00:00Z',
        openMinutes: 7,
        items: [{ orderItemId: 'item', productName: 'Pasta', quantity: 2, note: 'Ohne Knoblauch' }],
    };
    await page.route('**/api/preparation-tickets/stations', (route) =>
        route.fulfill({ json: { stations: [station], manager: true, service: false } }),
    );
    await page.route('**/api/preparation-tickets/amendments?*', (route) =>
        route.fulfill({ json: [] }),
    );
    let connected = true;
    await page.route('**/api/preparation-tickets/open?*', (route) =>
        connected
            ? route.fulfill({
                  json: {
                      station,
                      content: [ticket],
                      page: { number: 0, totalPages: 1, totalElements: 1 },
                  },
              })
            : route.abort(),
    );

    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto('/preparation-tickets');
    const start = page.getByRole('button', { name: 'Starten' });
    await expect(page.getByText('Pausiert')).toBeVisible();
    const workload = page.getByLabel('Auslastung').locator('dd');
    await expect(workload).toHaveText(['1', '0', '4', '0']);
    await expect(page.getByRole('article')).toContainText('2 × Pasta');
    await expect(page.getByRole('article')).toContainText('7 Min. offen');
    await expect(start).toBeEnabled();
    expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);

    connected = false;
    await expect(page.getByRole('alert')).toContainText('veraltet');
    await expect(start).toBeDisabled();
    station.capacity = 2;
    ticket.openMinutes = 8;
    ticket.status = 'IN_PROGRESS';
    connected = true;
    await expect(page.getByRole('button', { name: 'Fertig melden' })).toBeEnabled();
    await expect(workload).toHaveText(['0', '1', '2', '0']);
    await expect(page.getByRole('article')).toContainText('8 Min. offen');
    await expect(page.getByRole('article')).toHaveCount(1);
});

test('the kitchen decides on corrections of started tickets', async ({ page }) => {
    const station = {
        id: 'kitchen',
        name: 'Hauptküche',
        type: 'KITCHEN',
        active: true,
        acceptingOrders: true,
        capacity: 4,
        canPrepare: true,
    };
    const ticket = {
        id: 'ticket',
        tableName: '5',
        status: 'IN_PROGRESS',
        submittedAt: '2026-12-13T12:00:00Z',
        items: [{ orderItemId: 'item', productName: 'Pasta', quantity: 2 }],
    };
    const amendment = { version: 3, ticketId: ticket.id, author: 'Service', reason: 'Allergie' };
    const amendments = [
        { ...amendment, id: 'first', changes: 'Pasta: 2 ×, Notiz: Ohne Käse' },
        { ...amendment, id: 'second', changes: 'Pasta: 2 × entfernt' },
    ];
    await page.route('**/api/preparation-tickets/stations', (route) =>
        route.fulfill({ json: { stations: [station], manager: false, service: false } }),
    );
    await page.route('**/api/preparation-tickets/open?*', (route) =>
        route.fulfill({
            json: {
                station,
                content: [ticket],
                page: { number: 0, totalPages: 1, totalElements: 1 },
            },
        }),
    );
    await page.route('**/api/preparation-tickets/amendments?*', (route) =>
        route.fulfill({ json: amendments }),
    );
    const decisions: unknown[] = [];
    await page.route('**/api/preparation-tickets/ticket/amendments/*/*', (route) => {
        const [id, decision] = route.request().url().split('/').slice(-2);
        decisions.push({ id, decision, ...route.request().postDataJSON() });
        amendments.shift();
        return route.fulfill({ status: 204 });
    });

    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto('/preparation-tickets');
    const waiting = page.locator('app-ticket-amendment');
    await expect(waiting).toHaveCount(2);
    await expect(waiting.first()).toContainText('Notiz: Ohne Käse');
    await expect(waiting.first()).toContainText('Allergie');
    await waiting.last().getByText('Korrektur ablehnen').click();
    expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);

    await waiting.first().getByRole('button', { name: 'Korrektur freigeben' }).click();
    await expect(page.getByRole('status')).toContainText('Korrektur freigegeben');
    await expect(waiting).toHaveCount(1);

    // A rejection needs a reason. The list reloads every two seconds and must keep what was typed.
    const confirm = waiting.getByRole('button', { name: 'Ablehnung bestätigen' });
    await confirm.click();
    await waiting.getByLabel('Ablehnungsgrund').fill('Schon auf dem Teller');
    await page.waitForResponse('**/api/preparation-tickets/amendments?*');
    await confirm.click();
    await expect(page.getByRole('status')).toContainText('Korrektur abgelehnt');
    await expect(waiting).toHaveCount(0);
    expect(decisions).toEqual([
        { id: 'first', decision: 'approval', version: 3 },
        { id: 'second', decision: 'rejection', version: 3, reason: 'Schon auf dem Teller' },
    ]);
});

test('service delivers the drink before the rest of the order', async ({ page }) => {
    const tickets = ['Schänke', 'Küche'].map((stationName, index) => ({
        id: String(index),
        orderId: 'mixed',
        tableName: 'Tisch 5',
        stationName,
        status: 'READY',
        submittedAt: '2026-12-13T12:00:00Z',
        items: [
            { orderItemId: String(index), productName: index ? 'Pasta' : 'Wasser', quantity: 1 },
        ],
    }));
    await page.route('**/api/preparation-tickets/stations', (route) =>
        route.fulfill({ json: { stations: [], manager: false, service: true } }),
    );
    await page.route('**/api/preparation-tickets/ready?*', (route) =>
        route.fulfill({
            json: {
                content: tickets,
                page: { number: 0, totalPages: 1, totalElements: tickets.length },
            },
        }),
    );
    await page.route('**/api/preparation-tickets/*/status', (route) => {
        expect(route.request().postDataJSON()).toEqual({ status: 'DELIVERED' });
        expect(route.request().url()).toContain(`/${tickets[0].id}/status`);
        tickets.shift();
        return route.fulfill({ status: 204 });
    });
    await page.route('**/api/preparation-tickets/orders/mixed/status', (route) =>
        route.fulfill({ json: { status: tickets.length ? 'IN_PROGRESS' : 'DELIVERED' } }),
    );

    await page.goto('/preparation-tickets');
    await expect(page.getByRole('heading', { name: 'Tisch 5', exact: true })).toHaveCount(2);
    const deliver = page.getByRole('button', { name: 'Auslieferung bestätigen' });
    await deliver.first().click();
    await expect(page.getByRole('status')).toContainText('Weitere Positionen sind noch offen');
    await expect(page.getByRole('article')).toHaveCount(1);
    await deliver.click();
    await expect(page.getByRole('status')).toContainText('vollständig ausgeliefert');
    await expect(page.getByRole('article')).toHaveCount(0);
});
