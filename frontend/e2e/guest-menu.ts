import AxeBuilder from '@axe-core/playwright';
import { APIRequestContext, Browser, expect, Page } from '@playwright/test';

// Guests order real products that the kitchen or bar can prepare, so the guest specs create
// their own small menu with stations. They are named guest-*.spec.ts to run after
// categories.spec.ts, which starts with an empty category list.

export interface Station {
    id: string;
    name: string;
    type: 'KITCHEN' | 'BAR';
}

export interface GuestMenu {
    id: string;
    pasta: string;
    water: string;
    kitchen: Station;
    bar: Station;
}

export interface NewItem {
    productId: string;
    quantity: number;
    note?: string;
    extras?: { extraId: string; quantity: number }[];
}

async function create(request: APIRequestContext, url: string, data: object) {
    const response = await request.post(url, { data });
    expect(response.ok(), `POST ${url}: ${await response.text()}`).toBe(true);
    return (await response.json()) as { id: string };
}

export async function createGuestMenu(request: APIRequestContext): Promise<GuestMenu> {
    const suffix = `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
    const mains = await create(request, '/api/categories', {
        displayName: 'Hauptgerichte',
        internalName: `guest-mains-${suffix}`,
        lifecycleStatus: 'ACTIVE',
        extras: [{ name: 'Parmesan', surcharge: 1.5, maximumQuantity: 2 }],
    });
    const drinks = await create(request, '/api/categories', {
        displayName: 'Getränke',
        internalName: `guest-drinks-${suffix}`,
        lifecycleStatus: 'ACTIVE',
    });
    const product = { lifecycleStatus: 'ACTIVE', available: true };
    const pasta = await create(request, '/api/products', {
        ...product,
        name: 'Pasta',
        price: 12.5,
        categoryId: mains.id,
        extras: [{ name: 'Oliven', surcharge: 0.75, maximumQuantity: 1 }],
    });
    const water = await create(request, '/api/products', {
        ...product,
        name: 'Mineralwasser',
        price: 3.2,
        categoryId: drinks.id,
    });

    const station = async (name: string, type: Station['type']): Promise<Station> => {
        const created = await create(request, '/api/preparation-stations', {
            name,
            type,
            active: true,
            acceptingOrders: true,
            capacity: 4,
        });
        return { id: created.id, name, type };
    };
    const kitchen = await station(`Küche ${suffix}`, 'KITCHEN');
    const bar = await station(`Schänke ${suffix}`, 'BAR');
    for (const [target, category] of [
        [kitchen, mains],
        [bar, drinks],
    ] as const) {
        await create(request, '/api/station-routing-rules', {
            stationId: target.id,
            targetType: 'CATEGORY',
            targetId: category.id,
            active: true,
        });
    }

    // A fixed-date menu can coexist with the weekly menus used in management tests.
    const servingDate = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Europe/Berlin' }).format(
        new Date(),
    );
    const menu = await create(request, '/api/menus', {
        name: `Gäste-Speisekarte ${suffix}`,
        lifecycleStatus: 'ACTIVE',
        servingDays: { fixedDates: [servingDate] },
        servingTimeWindow: { startTime: '00:00', endTime: '00:00' },
    });
    const assignments = await request.post(`/api/menus/${menu.id}/categories`, {
        data: [
            { categoryId: mains.id, displayOrder: 1 },
            { categoryId: drinks.id, displayOrder: 2 },
        ],
    });
    await expect(assignments).toBeOK();

    return { id: menu.id, pasta: pasta.id, water: water.id, kitchen, bar };
}

export async function archiveGuestMenu(request: APIRequestContext, menu: GuestMenu | undefined) {
    if (menu) await expect(await request.delete(`/api/menus/${menu.id}`)).toBeOK();
}

export async function setAcceptingOrders(
    request: APIRequestContext,
    station: Station,
    acceptingOrders: boolean,
) {
    await updateStation(request, station, { acceptingOrders });
}

async function updateStation(
    request: APIRequestContext,
    { id, name, type }: Station,
    changes: { acceptingOrders?: boolean; staffIds?: string[] },
) {
    const response = await request.put(`/api/preparation-stations/${id}`, {
        data: { name, type, active: true, acceptingOrders: true, capacity: 4, ...changes },
    });
    await expect(response).toBeOK();
}

export async function assignStaff(request: APIRequestContext, station: Station) {
    const response = await request.get('/api/preparation-stations/staff');
    await expect(response).toBeOK();
    const staff: { id: string; email: string }[] = await response.json();
    const email = station.type.toLowerCase() + '@gig.local';
    const member = staff.find((person) => person.email === email);
    if (!member) throw new Error(`Missing demo account ${email}`);
    await updateStation(request, station, { staffIds: [member.id] });
}

export async function openTickets(
    browser: Browser,
    baseURL: string | undefined,
    target: Station | 'service',
) {
    const role = target === 'service' ? target : target.type.toLowerCase();
    const context = await browser.newContext({
        baseURL,
        storageState: { cookies: [], origins: [] },
        extraHTTPHeaders: {},
        viewport: { width: 390, height: 844 },
    });
    const page = await context.newPage();
    await page.goto('/login?returnUrl=%2Fpreparation-tickets');
    await page.getByLabel('E-Mail-Adresse').fill(role + '@gig.local');
    await page.getByLabel('Passwort').fill('gig-demo');
    await page.getByRole('button', { name: 'Anmelden', exact: true }).click();
    await expect(page.getByRole('heading', { name: 'Aufträge', exact: true })).toBeVisible();
    if (target !== 'service') {
        const button = page.getByRole('button', { name: target.name });
        const heading = page.getByRole('heading', { name: target.name });
        await expect(button.or(heading).first()).toBeVisible();
        if (await button.isVisible()) await button.click();
    }
    return page;
}

// Set up carts directly for tests focused on editing or submitting orders.
export async function addItem(request: APIRequestContext, table: string, item: NewItem) {
    const response = await request.post('/api/order-drafts/current/items', {
        headers: { Authorization: `Bearer ${table}` },
        data: { note: '', extras: [], ...item },
    });
    expect(response.status()).toBe(201);
}

export async function emptyCart(request: APIRequestContext, table: string) {
    const headers = { Authorization: `Bearer ${table}` };
    const cart = await (await request.get('/api/order-drafts/current', { headers })).json();
    for (const item of cart.items) {
        await request.delete(`/api/order-drafts/current/items/${item.id}`, { headers });
    }
}

export async function expectNoAccessibilityViolations(page: Page) {
    const results = await new AxeBuilder({ page }).analyze();
    expect(results.violations).toEqual([]);
}

export async function expectToFitScreen(page: Page) {
    const fitsScreen = await page.evaluate(
        () => document.documentElement.scrollWidth <= window.innerWidth,
    );
    expect(fitsScreen).toBe(true);
}
