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
