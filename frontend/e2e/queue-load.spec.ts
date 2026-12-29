import { randomUUID } from 'node:crypto';
import { expect, test } from '@playwright/test';
import { addItem, archiveGuestMenu, createGuestMenu, type GuestMenu } from './guest-menu';

test.skip(process.env['GIG_DEMO_TABLES'] !== '20', 'Run US44 separately with 20 demo tables.');

let menu: GuestMenu | undefined;

test.afterAll(async ({ request }) => {
    await archiveGuestMenu(request, menu);
});

test('kitchen and bar update within three seconds with 200 open items', async ({
    browser,
    playwright,
    request,
    baseURL,
}) => {
    test.setTimeout(120_000);
    const anonymous = { baseURL, storageState: { cookies: [], origins: [] }, extraHTTPHeaders: {} };
    const guest = await playwright.request.newContext(anonymous);
    expect((await guest.get('/api/auth/me')).status()).toBe(401);
    menu = await createGuestMenu(request);
    const { pasta, water } = menu;
    const tables = Array.from({ length: 20 }, (_, i) => 'demo-table-' + (i + 1));

    async function addPair(table: string, note: string) {
        for (const productId of [pasta, water]) {
            await addItem(guest, table, { productId, quantity: 1, note });
        }
    }

    async function submit(table: string) {
        const headers = { Authorization: 'Bearer ' + table };
        const cart = await guest.get('/api/order-drafts/current', { headers });
        const data = { submissionKey: randomUUID(), cartVersion: (await cart.json()).version };
        const start = performance.now();
        const order = await guest.post('/api/orders', { headers, data });
        expect(order.status()).toBe(201);
        return start;
    }

    for (const table of tables) {
        for (let i = 1; i <= 5; i++) await addPair(table, 'Start ' + i);
        await submit(table);
    }

    const boards = await Promise.all(
        ['kitchen', 'bar'].map(async (role) => {
            const page = await browser.newPage(anonymous);
            await page.goto('/login?returnUrl=%2Fpreparation-tickets');
            await page.getByLabel('E-Mail-Adresse', { exact: true }).fill(role + '@gig.local');
            await page.getByLabel('Passwort', { exact: true }).fill('gig-demo');
            await page.getByRole('button', { name: 'Anmelden', exact: true }).click();
            await expect(page.locator('article li')).toHaveCount(100);
            return page;
        }),
    );

    const times: number[] = [];
    for (const table of tables) {
        const note = 'Order for ' + table + '!';
        await addPair(table, note);
        const start = await submit(table);
        await Promise.all(
            boards.map((page) =>
                page.locator('article li').filter({ hasText: note }).waitFor({ timeout: 10_000 }),
            ),
        );
        times.push(performance.now() - start);
    }
    times.sort((a, b) => a - b);
    const p95 = times[Math.ceil(times.length * 0.95) - 1];
    const onTime = times.filter((ms) => ms <= 3000).length;
    console.log(
        `${onTime}/20 within 3s, p95 ${Math.round(p95)} ms, max ${Math.round(Math.max(...times))} ms`,
    );
    expect(p95).toBeLessThanOrEqual(3000);

    const bar = boards[1];
    await bar.context().setOffline(true);
    await expect(bar.getByRole('alert')).toContainText('veraltet');
    await bar.context().setOffline(false);
    await expect(bar.getByRole('alert')).toHaveCount(0);
    for (const page of boards) {
        await expect(page.locator('article')).toHaveCount(40);
        await page.reload();
        await expect(page.locator('article li')).toHaveCount(120);
        await expect(page.locator('article')).toHaveCount(40);
        await page.close();
    }
    await guest.dispose();
});
