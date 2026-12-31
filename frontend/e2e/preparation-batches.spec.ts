import { expect, test } from '@playwright/test';
import { randomUUID } from 'node:crypto';
import { createServer } from 'node:http';
import {
    addItem,
    archiveGuestMenu,
    createGuestMenu,
    emptyCart,
    expectNoAccessibilityViolations,
    expectToFitScreen,
    type GuestMenu,
} from './guest-menu';

let menu: GuestMenu | undefined;

test.afterAll(async ({ request }) => {
    await archiveGuestMenu(request, menu);
});

test('staff review a suggestion and remove a waiting item without changing orders', async ({
    request,
    page,
}) => {
    menu = await createGuestMenu(request);
    const { pasta, kitchen } = menu;
    for (const table of ['demo-table-1', 'demo-table-2', 'demo-table-1']) {
        await emptyCart(request, table);
        await addItem(request, table, { productId: pasta, quantity: 1 });
        await addItem(request, table, { productId: pasta, quantity: 2, note: 'Ohne Salz' });
        const headers = { Authorization: 'Bearer ' + table };
        const cart = await request.get('/api/order-drafts/current', { headers });
        const data = { submissionKey: randomUUID(), cartVersion: (await cart.json()).version };
        expect((await request.post('/api/orders', { headers, data })).status()).toBe(201);
    }

    await page.setViewportSize({ width: 320, height: 844 });
    await page.goto('/preparation-tickets');
    await page.getByRole('button', { name: kitchen.name }).click();
    await expect(page.getByRole('heading', { name: kitchen.name })).toBeVisible();
    await page.getByRole('button', { name: 'Gruppen planen' }).click();
    const plans = page.getByRole('region', { name: 'Gruppenplanung' });
    const suggest = plans.getByRole('button', { name: 'KI-Vorschlag erstellen' });
    await suggest.click();
    await expect(plans.getByRole('alert')).toContainText('Auftragsliste bleibt unverändert');
    await expect(page.getByRole('article')).toHaveCount(3);

    const batches = `/api/preparation-stations/${kitchen.id}/batches`;
    let prompt = '';
    let content = '1,4';
    const ai = createServer((req, res) => {
        req.on('data', (chunk) => (prompt += chunk));
        req.on('end', () => {
            res.setHeader('Content-Type', 'application/json');
            res.end(JSON.stringify({ choices: [{ message: { content } }] }));
        });
    });
    await new Promise<void>((resolve) => ai.listen(18081, '127.0.0.1', resolve));
    try {
        expect((await request.post(batches)).status()).toBe(503);
        expect((await (await request.get(batches)).json()).content).toHaveLength(0);

        content = '1,2';
        await suggest.click();
        await plans.getByRole('button', { name: 'Verwerfen' }).click();
        await expect(plans.getByText('Pasta · Verworfen')).toBeVisible();
        expect(prompt).not.toMatch(/Tisch|Pasta|Salz|demo-table/);
        await suggest.click();
        await expect(plans.getByText('Pasta · Entwurf')).toBeVisible();
    } finally {
        ai.closeAllConnections();
        ai.close();
    }

    const draft = (await (await request.get(batches + '?status=DRAFT')).json()).content[0];
    await plans.getByRole('button', { name: 'Bearbeiten' }).click();
    const choices = plans.getByRole('checkbox');
    await expect(choices).toHaveCount(3);
    await choices.last().check();
    await plans.getByRole('button', { name: 'Gruppe speichern' }).click();
    await expect(plans.getByText(/Bearbeitet · Demo Manager/)).toBeVisible();
    const stale = await request.post(`${batches}/${draft.id}/approve?version=${draft.version}`);
    expect(stale.status()).toBe(409);

    await plans.getByRole('button', { name: 'Freigeben' }).click();
    await expect(plans.getByText('Pasta · Freigegeben')).toBeVisible();
    await plans.getByLabel('Produkt').fill('past');
    await plans.getByLabel('Gruppenstatus').selectOption('APPROVED');
    await plans.getByRole('button', { name: 'Gruppen suchen' }).click();
    await expect(plans.getByText('Pasta · Verworfen')).toHaveCount(0);
    const remove = plans.getByRole('button', { name: 'Aus Plan nehmen' });
    await expect(remove).toHaveCount(3);
    await remove.last().click();
    await expect(remove).toHaveCount(2);
    await expect(page.getByRole('article').getByText('Wartet', { exact: true })).toHaveCount(3);
    await expectNoAccessibilityViolations(page);
    await expectToFitScreen(page);
});
