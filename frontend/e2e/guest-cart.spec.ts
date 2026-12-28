import { expect, test } from '@playwright/test';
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

test('guest edits, reloads and removes a saved cart item', async ({ page, request }) => {
    await addItem(request, 'demo-table-1', {
        productId: menu!.pasta,
        quantity: 2,
        note: 'No salt',
    });

    await page.goto('/cart#access=demo-table-1');
    await expect(page.getByText('Note: No salt')).toBeVisible();
    await expect(page.getByText('Total: €25.00')).toBeVisible();

    await page.getByRole('button', { name: 'Edit Pasta', exact: true }).click();
    await page.getByLabel('Servings').fill('3');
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
    await expect(page.getByRole('button', { name: 'Place order', exact: true })).toBeDisabled();
});

test('tables only see their own cart and invalid access shows no cart', async ({
    page,
    request,
    browser,
    baseURL,
}) => {
    await addItem(request, 'demo-table-1', { productId: menu!.water, quantity: 1 });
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
    // Products get extras with US13. Until then the product lookup is given one here.
    const parmesan = '20000000-0000-0000-0000-000000000001';
    await page.route('**/api/order-drafts/products/*', async (route) => {
        const response = await route.fetch();
        const product = await response.json();
        const extra = { id: parmesan, name: 'Parmesan', surcharge: 1.5, maximumQuantity: 2 };
        await route.fulfill({ response, json: { ...product, extras: { [parmesan]: extra } } });
    });
    await addItem(request, 'demo-table-2', { productId: menu!.pasta, quantity: 1 });
    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto('/cart#access=demo-table-2');

    await page.getByRole('button', { name: 'Edit Pasta', exact: true }).click();
    await page.getByLabel('Parmesan').fill('3');
    await expect(page.getByRole('button', { name: 'Save item' })).toBeDisabled();
    await page.getByLabel('Parmesan').fill('1');
    await expect(page.getByRole('button', { name: 'Save item' })).toBeEnabled();

    await expectNoAccessibilityViolations(page);
    await expectToFitScreen(page);

    await page.getByRole('button', { name: 'Cancel', exact: true }).click();
    await expect(page.getByRole('button', { name: 'Edit Pasta', exact: true })).toBeFocused();
});
