import AxeBuilder from '@axe-core/playwright';
import { APIRequestContext, expect, Page, test } from '@playwright/test';

// Sample products of the backend's cart-demo profile
const PASTA = '10000000-0000-0000-0000-000000000001';
const WATER = '10000000-0000-0000-0000-000000000002';
const PARMESAN = '20000000-0000-0000-0000-000000000001';

interface NewItem {
    productId: string;
    quantity: number;
    note?: string;
    extras?: { extraId: string; quantity: number }[];
}

// Items are added from the menu page, which is not built yet,
// so the tests put them into the cart through the API.
async function addItem(request: APIRequestContext, table: string, item: NewItem) {
    const response = await request.post('/api/order-drafts/current/items', {
        headers: { Authorization: `Bearer ${table}` },
        data: { note: '', extras: [], ...item },
    });
    expect(response.status()).toBe(201);
}

async function emptyCart(request: APIRequestContext, table: string) {
    const headers = { Authorization: `Bearer ${table}` };
    const cart = await (await request.get('/api/order-drafts/current', { headers })).json();
    for (const item of cart.items) {
        await request.delete(`/api/order-drafts/current/items/${item.id}`, { headers });
    }
}

async function expectNoAccessibilityViolations(page: Page) {
    const results = await new AxeBuilder({ page }).analyze();
    expect(results.violations).toEqual([]);
}

test.beforeEach(async ({ request }) => {
    await emptyCart(request, 'demo-table-1');
    await emptyCart(request, 'demo-table-2');
});

test('guest edits, reloads and removes a saved cart item', async ({ page, request }) => {
    await addItem(request, 'demo-table-1', {
        productId: PASTA,
        quantity: 2,
        note: 'No salt',
        extras: [{ extraId: PARMESAN, quantity: 2 }],
    });

    await page.goto('/cart#access=demo-table-1');
    await expect(page.getByText('Note: No salt')).toBeVisible();
    await expect(page.getByText('Total: €31.00')).toBeVisible();

    await page.getByRole('button', { name: 'Edit Pasta', exact: true }).click();
    await page.getByLabel('Servings').fill('3');
    await page.getByLabel('Parmesan').fill('0');
    await expectNoAccessibilityViolations(page);
    await page.getByRole('button', { name: 'Save item' }).click();
    await expect(page.getByText('Total: €37.50')).toBeVisible();

    await page.reload();
    await expect(page.getByText('Total: €37.50')).toBeVisible();
    await page.getByRole('button', { name: 'Check cart', exact: true }).click();
    await expect(page.getByRole('status')).toContainText('Your cart is valid');
    await expectNoAccessibilityViolations(page);

    await page.getByRole('button', { name: 'Remove Pasta', exact: true }).click();
    await expect(page.getByText('Your cart is empty.')).toBeVisible();
    await expect(page.getByRole('button', { name: 'Check cart', exact: true })).toBeDisabled();
});

test('tables only see their own cart and invalid access shows no cart', async ({
    page,
    request,
    browser,
    baseURL,
}) => {
    await addItem(request, 'demo-table-1', { productId: WATER, quantity: 1 });
    await page.goto('/cart#access=demo-table-1');
    await expect(page.getByText('Total: €3.20')).toBeVisible();

    // A separate context has its own sessionStorage, like a second guest's phone.
    const otherGuest = await browser.newContext({ baseURL });
    try {
        const guest = await otherGuest.newPage();
        await guest.goto('/cart#access=demo-table-2');
        await expect(guest.getByText('Your cart is empty.')).toBeVisible();

        await guest.goto('/cart#access=revoked');
        await expect(guest.getByRole('alert')).toContainText('Invalid or expired guest access');
        await expect(guest.getByRole('button', { name: 'Check cart', exact: true })).toHaveCount(0);
    } finally {
        await otherGuest.close();
    }
});

test('editor works on a phone and enforces extra limits', async ({ page, request }) => {
    await addItem(request, 'demo-table-2', { productId: PASTA, quantity: 1 });
    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto('/cart#access=demo-table-2');

    await page.getByRole('button', { name: 'Edit Pasta', exact: true }).click();
    await page.getByLabel('Parmesan').fill('3');
    await expect(page.getByRole('button', { name: 'Save item' })).toBeDisabled();
    await page.getByLabel('Parmesan').fill('1');
    await expect(page.getByRole('button', { name: 'Save item' })).toBeEnabled();

    await expectNoAccessibilityViolations(page);
    const fitsScreen = await page.evaluate(
        () => document.documentElement.scrollWidth <= window.innerWidth,
    );
    expect(fitsScreen).toBe(true);

    await page.getByRole('button', { name: 'Cancel', exact: true }).click();
    await expect(page.getByRole('button', { name: 'Edit Pasta', exact: true })).toBeFocused();
});
