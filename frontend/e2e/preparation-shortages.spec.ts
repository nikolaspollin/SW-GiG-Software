import { expect, test } from '@playwright/test';
import {
    addItem,
    archiveGuestMenu,
    createGuestMenu,
    emptyCart,
    expectNoAccessibilityViolations,
    expectToFitScreen,
} from './guest-menu';

test('kitchen reports a shortage and service adjusts the guest order', async ({
    page,
    browser,
    baseURL,
    request,
}) => {
    const menu = await createGuestMenu(request);
    const station = menu.kitchen;
    const staff = await (await request.get('/api/preparation-stations/staff')).json();
    const cook = staff.find((member: { email: string }) => member.email === 'kitchen@gig.local');
    await expect(
        await request.put('/api/preparation-stations/' + station.id, {
            data: {
                name: station.name,
                type: station.type,
                active: true,
                acceptingOrders: true,
                capacity: 4,
                staffIds: [cook.id],
            },
        }),
    ).toBeOK();

    await emptyCart(request, 'demo-table-1');
    await addItem(request, 'demo-table-1', { productId: menu.pasta, quantity: 2 });
    await addItem(request, 'demo-table-1', { productId: menu.water, quantity: 1 });
    await page.context().clearCookies();
    await page.context().setExtraHTTPHeaders({});
    await page.goto('/cart#access=demo-table-1');
    await page.getByRole('button', { name: 'Edit Pasta' }).click();
    await page.getByLabel('Parmesan').fill('1');
    await page.getByRole('button', { name: 'Save item' }).click();
    await expect(page.getByText('Total: €31.20')).toBeVisible();
    await page.getByRole('button', { name: 'Place order', exact: true }).click();
    await expect(page.getByRole('heading', { name: 'Your order' })).toBeVisible();

    async function signIn(role: string) {
        const context = await browser.newContext({
            baseURL,
            storageState: { cookies: [], origins: [] },
            extraHTTPHeaders: {},
            viewport: { width: 390, height: 844 },
        });
        const view = await context.newPage();
        await view.goto('/login?returnUrl=%2Fpreparation-tickets');
        await view.getByLabel('E-Mail-Adresse').fill(role + '@gig.local');
        await view.getByLabel('Passwort').fill('gig-demo');
        await view.getByRole('button', { name: 'Anmelden', exact: true }).click();
        await expect(view.getByRole('heading', { name: 'Aufträge', exact: true })).toBeVisible();
        return view;
    }

    const kitchen = await signIn('kitchen');
    const service = await signIn('service');
    try {
        await expect(kitchen.getByRole('heading', { level: 2 }).first()).toBeVisible();
        const option = kitchen.getByRole('button', { name: station.name });
        if (await option.isVisible()) await option.click();
        const report = kitchen.getByText('Zutat fehlt', { exact: true });
        await report.click();
        await kitchen.getByLabel('Was fehlt?').fill('Pasta aus');
        await kitchen.getByRole('button', { name: 'Service informieren' }).click();
        await kitchen.getByText('Meldung bearbeiten', { exact: true }).click();
        await kitchen.getByRole('button', { name: 'Meldung zurückziehen' }).click();
        await expect(kitchen.getByRole('button', { name: 'Starten' })).toBeEnabled();
        await expect(kitchen.getByLabel('Was fehlt?')).toBeHidden();

        await report.click();
        await kitchen.getByLabel('Was fehlt?').fill('Nur noch eine Portion Pasta');
        await kitchen.waitForResponse('**/api/preparation-tickets/open?*');
        await expectNoAccessibilityViolations(kitchen);
        await expectToFitScreen(kitchen);
        await kitchen.getByRole('button', { name: 'Service informieren' }).click();
        await expect(kitchen.getByText('Wartet auf den Service')).toBeVisible();
        await expect(kitchen.getByRole('button', { name: 'Starten' })).toHaveCount(0);

        await expect(service.getByText('Nur noch eine Portion Pasta')).toBeVisible();
        await expect(service.getByRole('spinbutton', { name: /Parmesan/ })).toBeVisible();
        await service.getByRole('spinbutton', { name: /Neue Menge/ }).fill('1');
        await service.waitForResponse('**/api/preparation-tickets/shortages?*');
        await expectNoAccessibilityViolations(service);
        await expectToFitScreen(service);
        await service.getByRole('button', { name: 'Korrektur bestätigen' }).click();
        await expect(service.getByText('Bestellung korrigiert.')).toBeVisible();
        await service.getByRole('button', { name: 'Filter und Verlauf' }).click();
        await service.getByLabel('Tisch der Meldung').fill('Tisch 1');
        await service.getByRole('combobox', { name: 'Status' }).selectOption('CORRECTED');
        await service.getByRole('button', { name: 'Meldungen suchen' }).click();
        await expect(service.getByText('Pasta · 2 → 1')).toBeVisible();
        await expectNoAccessibilityViolations(service);
        await expectToFitScreen(service);
        await expect(kitchen.getByRole('button', { name: 'Starten' })).toBeEnabled();
        await expect(kitchen.getByRole('article')).toContainText('1 × Pasta');
        await page.reload();
        await expect(page.getByText('1 × Parmesan per serving')).toBeVisible();
        await expect(page.getByText('Total: €17.20')).toBeVisible();
    } finally {
        await kitchen.context().close();
        await service.context().close();
        await archiveGuestMenu(request, menu);
    }
});
