import { expect, test } from '@playwright/test';
import {
    addItem,
    archiveGuestMenu,
    createGuestMenu,
    emptyCart,
    expectNoAccessibilityViolations,
    expectToFitScreen,
    GuestMenu,
    setAcceptingOrders,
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

test('guest orders without a staff login and sees the confirmation', async ({ page }) => {
    await page.context().clearCookies();
    await page.context().setExtraHTTPHeaders({});
    expect((await page.request.get('/api/auth/me')).status()).toBe(401);
    await addItem(page.request, 'demo-table-1', {
        productId: menu!.pasta,
        quantity: 2,
        note: 'No garlic',
    });
    await addItem(page.request, 'demo-table-1', { productId: menu!.water, quantity: 1 });
    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto('/cart#access=demo-table-1');
    await expect(page.getByText('Total: €28.20')).toBeVisible();

    await page.getByRole('button', { name: 'Place order', exact: true }).click();

    await expect(page).toHaveURL(/\/orders\/[0-9a-f-]{36}$/);
    await expect(page.getByRole('heading', { name: 'Your order', level: 1 })).toBeFocused();
    await expect(page.getByText('Order received')).toBeVisible();
    await expect(page.getByText('Tisch 1')).toBeVisible();
    await expect(page.getByRole('heading', { name: '2 × Pasta' })).toBeVisible();
    await expect(page.getByText('Note: No garlic')).toBeVisible();
    await expect(page.getByRole('heading', { name: '1 × Mineralwasser' })).toBeVisible();
    await expect(page.getByText('Total: €28.20')).toBeVisible();
    await expectNoAccessibilityViolations(page);
    await expectToFitScreen(page);

    // The confirmation can be opened again, and the ordered items have left the cart.
    await page.reload();
    await expect(page.getByText('Total: €28.20')).toBeVisible();
    await page.getByRole('link', { name: 'Back to your cart' }).click();
    await expect(page.getByText('Your cart is empty.')).toBeVisible();
});

test('a paused bar stops the order and keeps the cart', async ({ page, request }) => {
    await addItem(request, 'demo-table-2', { productId: menu!.water, quantity: 2 });
    await page.goto('/cart#access=demo-table-2');
    await expect(page.getByRole('heading', { name: '2 × Mineralwasser' })).toBeVisible();

    await setAcceptingOrders(request, menu!.bar, false);
    try {
        await page.getByRole('button', { name: 'Place order', exact: true }).click();
        await expect(page.getByRole('alert')).toContainText(
            "Mineralwasser can't be prepared right now",
        );
        await expect(page).toHaveURL(/\/cart$/);
        await expect(page.getByRole('heading', { name: '2 × Mineralwasser' })).toBeVisible();
        await expectNoAccessibilityViolations(page);
    } finally {
        await setAcceptingOrders(request, menu!.bar, true);
    }

    await page.getByRole('button', { name: 'Place order', exact: true }).click();
    await expect(page.getByText('Order received')).toBeVisible();
});

test('another guest changing the cart is shown before anything is ordered', async ({
    page,
    request,
}) => {
    await addItem(request, 'demo-table-1', { productId: menu!.pasta, quantity: 1 });
    await page.goto('/cart#access=demo-table-1');
    await expect(page.getByText('Total: €12.50')).toBeVisible();

    // Someone else at the table changes the quantity on their phone.
    const headers = { Authorization: 'Bearer demo-table-1' };
    const cart = await (await request.get('/api/order-drafts/current', { headers })).json();
    const changed = await request.put(`/api/order-drafts/current/items/${cart.items[0].id}`, {
        headers,
        data: { productId: menu!.pasta, quantity: 3, note: '', extras: [] },
    });
    expect(changed.ok()).toBe(true);

    await page.getByRole('button', { name: 'Place order', exact: true }).click();
    await expect(page.getByRole('alert')).toContainText('Your cart changed since you last saw it');
    await expect(page.getByRole('heading', { name: '3 × Pasta' })).toBeVisible();
    await expect(page.getByText('Total: €37.50')).toBeVisible();
    await expect(page).toHaveURL(/\/cart$/);
    await expectNoAccessibilityViolations(page);

    await page.getByRole('button', { name: 'Place order', exact: true }).click();
    await expect(page.getByText('Order received')).toBeVisible();
    await expect(page.getByRole('heading', { name: '3 × Pasta' })).toBeVisible();
    await expect(page.getByText('Total: €37.50')).toBeVisible();
});

test('after a lost response the next cart becomes its own order', async ({ page, request }) => {
    await addItem(request, 'demo-table-2', { productId: menu!.pasta, quantity: 1 });
    await page.goto('/cart#access=demo-table-2');
    await expect(page.getByText('Total: €12.50')).toBeVisible();

    // The order reaches the restaurant, but its response never arrives.
    await page.route(
        '**/api/orders',
        async (route) => {
            await route.fetch();
            await route.abort('connectionfailed');
        },
        { times: 1 },
    );
    await page.getByRole('button', { name: 'Place order', exact: true }).click();
    await expect(page.getByRole('alert')).toContainText('Could not reach the restaurant');

    await addItem(request, 'demo-table-2', { productId: menu!.water, quantity: 1 });
    await page.getByRole('button', { name: 'Refresh cart', exact: true }).click();
    await expect(page.getByRole('heading', { name: '1 × Mineralwasser' })).toBeVisible();
    await expect(page.getByRole('heading', { name: '1 × Pasta' })).toHaveCount(0);

    await page.getByRole('button', { name: 'Place order', exact: true }).click();
    await expect(page.getByText('Order received')).toBeVisible();
    await expect(page.getByRole('heading', { name: '1 × Mineralwasser' })).toBeVisible();
    await expect(page.getByRole('heading', { name: '1 × Pasta' })).toHaveCount(0);
    await page.getByRole('link', { name: 'Back to your cart' }).click();
    await expect(page.getByText('Your cart is empty.')).toBeVisible();
});
