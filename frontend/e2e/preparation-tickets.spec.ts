import AxeBuilder from '@axe-core/playwright';
import { expect, test } from '@playwright/test';

test('a paused kitchen keeps its tickets through a lost connection', async ({ page }) => {
    const station = {
        id: 'kitchen',
        name: 'Hauptküche',
        type: 'KITCHEN',
        active: true,
        acceptingOrders: false,
        canPrepare: true,
    };
    const ticket = {
        id: 'ticket',
        tableName: '5',
        status: 'QUEUED',
        submittedAt: '2026-12-13T12:00:00Z',
        items: [{ orderItemId: 'item', productName: 'Pasta', quantity: 2, note: 'Ohne Knoblauch' }],
    };
    await page.route('**/api/preparation-tickets/stations', (route) =>
        route.fulfill({ json: { stations: [station], manager: false, service: false } }),
    );
    let connected = true;
    await page.route('**/api/preparation-tickets/open?*', (route) =>
        connected
            ? route.fulfill({
                  json: { content: [ticket], page: { number: 0, totalPages: 1, totalElements: 1 } },
              })
            : route.abort(),
    );

    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto('/preparation-tickets');
    const start = page.getByRole('button', { name: 'Starten' });
    await expect(page.getByText('Pausiert')).toBeVisible();
    await expect(page.getByRole('article')).toContainText('2 × Pasta');
    await expect(start).toBeEnabled();
    expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);

    connected = false;
    await expect(page.getByRole('alert')).toContainText('veraltet');
    await expect(start).toBeDisabled();
    connected = true;
    await expect(start).toBeEnabled();
    await expect(page.getByRole('article')).toHaveCount(1);
});
