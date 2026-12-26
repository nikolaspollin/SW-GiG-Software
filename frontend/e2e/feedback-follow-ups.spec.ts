import AxeBuilder from '@axe-core/playwright';
import { APIRequestContext, Browser, expect, Page, test } from '@playwright/test';

const TABLE_ONE = 'demo-table-1';
const TABLE_TWO = 'demo-table-2';
const E2E_CSRF_TOKEN = 'e2e-csrf-token';

interface CreatedFeedback {
    id: string;
    rating: number;
    text: string | null;
}

async function clearFeedback(request: APIRequestContext, table: string) {
    const headers = { Authorization: `Bearer ${table}` };
    const response = await request.get('/api/feedback/current', { headers });
    if (response.status() !== 200) return;
    const entries: CreatedFeedback[] = await response.json();
    for (const entry of entries) {
        const deleted = await request.delete(`/api/feedback/${entry.id}`, { headers });
        expect(deleted.status()).toBe(204);
    }
}

async function createFeedback(
    request: APIRequestContext,
    table: string,
    rating: number,
    text: string,
): Promise<CreatedFeedback> {
    const response = await request.post('/api/feedback', {
        headers: { Authorization: `Bearer ${table}` },
        data: { rating, text },
    });
    expect(response.status()).toBe(201);
    return response.json();
}

async function expectNoAccessibilityViolations(page: Page) {
    const results = await new AxeBuilder({ page }).analyze();
    expect(results.violations).toEqual([]);
}

async function expectToFitScreen(page: Page) {
    const fitsScreen = await page.evaluate(
        () => document.documentElement.scrollWidth <= window.innerWidth,
    );
    expect(fitsScreen).toBe(true);
}

async function expectTouchTargets(page: Page) {
    const tooSmall = await page.evaluate(() =>
        [...document.querySelectorAll('button, input, select, textarea')]
            .filter((element) => {
                const rect = element.getBoundingClientRect();
                return rect.width > 0 && rect.height > 0 && rect.height < 44;
            })
            .map((element) => (element.textContent || element.getAttribute('name') || element.tagName).trim()),
    );
    expect(tooSmall).toEqual([]);
}

async function signInAsService(browser: Browser) {
    const context = await browser.newContext({
        storageState: { cookies: [], origins: [] },
        extraHTTPHeaders: {},
    });
    const page = await context.newPage();
    await page.goto('/login');
    await page.getByLabel('E-Mail-Adresse', { exact: true }).fill('service@gig.local');
    await page.getByLabel('Passwort', { exact: true }).fill('gig-demo');
    await page.getByRole('button', { name: 'Anmelden', exact: true }).click();
    await expect(page.getByRole('button', { name: 'Abmelden', exact: true })).toBeVisible();
    return { context, page };
}

test.beforeEach(async ({ request }) => {
    await clearFeedback(request, TABLE_ONE);
    await clearFeedback(request, TABLE_TWO);
});

test('manager searches feedback and manages follow-ups while service sees the assigned one', async ({
    page,
    browser,
}) => {
    await createFeedback(page.request, TABLE_ONE, 2, 'Lange Wartezeit beim Nachtisch');
    await createFeedback(page.request, TABLE_TWO, 5, 'Sehr freundlich und schnell');

    await page.goto('/admin/feedback');
    await expect(page.getByRole('heading', { name: 'Feedback', level: 1 })).toBeVisible();
    await expect(page.getByRole('article')).toHaveCount(2);
    await expectNoAccessibilityViolations(page);

    // Filter by table and rating.
    await page.getByRole('searchbox', { name: 'Tisch' }).fill('Tisch 1');
    await page.getByRole('combobox', { name: 'Bewertung' }).selectOption('2');
    await page.getByRole('button', { name: 'Suchen', exact: true }).click();
    await expect(page.getByRole('article')).toHaveCount(1);
    const card = page.getByRole('article').filter({ hasText: 'Lange Wartezeit beim Nachtisch' });
    await expect(card).toBeVisible();
    await expect(page.getByText('Sehr freundlich und schnell')).toHaveCount(0);
    await expectNoAccessibilityViolations(page);

    // Create the first follow-up for the table's service staff.
    await card.getByRole('button', { name: 'Maßnahme anlegen: Tisch 1, 2 von 5' }).click();
    const editor = page.getByRole('form', { name: 'Maßnahme' });
    await expect(page.getByRole('heading', { name: 'Maßnahme anlegen' })).toBeFocused();
    await expect(editor).toBeVisible();
    await expectNoAccessibilityViolations(page);
    await editor.getByRole('combobox', { name: 'Servicekraft' }).selectOption({ label: 'Demo Service' });
    await editor.getByLabel('Fällig am').fill('2026-12-30');
    await editor.getByLabel('Aufgabe').fill('Küche nachfragen und Gast informieren');
    await editor.getByRole('button', { name: 'Maßnahme speichern' }).click();

    await expect(page.locator('p.status-message')).toContainText('Maßnahme angelegt.');
    await expect(editor).toHaveCount(0);
    await expect(card).toContainText('Küche nachfragen und Gast informieren');
    await expect(card).toContainText('Offen');
    await expect(card).toContainText('Demo Service');
    await expect(card).toContainText('Fällig am 30.12.2026');

    // Edit the follow-up: change status, note and assignee.
    await card.getByRole('button', { name: 'Bearbeiten: Küche nachfragen und Gast informieren' }).click();
    await expect(page.getByRole('heading', { name: 'Maßnahme bearbeiten' })).toBeFocused();
    await expect(editor.getByLabel('Fällig am')).toHaveValue('2026-12-30');
    await expect(editor.getByLabel('Aufgabe')).toHaveValue('Küche nachfragen und Gast informieren');
    await editor.getByRole('combobox', { name: 'Status', exact: true }).selectOption('IN_PROGRESS');
    await editor.getByLabel('Aufgabe').fill('Gast zurückrufen und Koch fragen');
    await editor.getByRole('button', { name: 'Maßnahme speichern' }).click();

    await expect(page.locator('p.status-message')).toContainText('Maßnahme gespeichert.');
    await expect(editor).toHaveCount(0);
    await expect(card).toContainText('In Arbeit');
    await expect(card).toContainText('Gast zurückrufen und Koch fragen');

    // Create a second follow-up and cancel it again; it stays visible with its feedback.
    await card.getByRole('button', { name: 'Maßnahme anlegen: Tisch 1, 2 von 5' }).click();
    await expect(editor).toBeVisible();
    await editor.getByLabel('Fällig am').fill('2026-12-31');
    await editor.getByLabel('Aufgabe').fill('Zweite Maßnahme');
    await editor.getByRole('button', { name: 'Maßnahme speichern' }).click();
    await expect(page.locator('p.status-message')).toContainText('Maßnahme angelegt.');
    await expect(editor).toHaveCount(0);
    await expect(card).toContainText('Zweite Maßnahme');

    await card.getByRole('button', { name: 'Stornieren: Zweite Maßnahme' }).click();
    const dialog = page.getByRole('dialog', { name: 'Maßnahme stornieren?' });
    await expect(dialog).toBeVisible();
    await expectNoAccessibilityViolations(page);
    await dialog.getByRole('button', { name: 'Stornieren', exact: true }).click();
    await expect(dialog).toBeHidden();
    await expect(page.locator('p.status-message')).toContainText('Maßnahme storniert.');
    await expect(card).toContainText('Storniert');
    await expect(card.getByRole('button', { name: 'Bearbeiten: Zweite Maßnahme' })).toHaveCount(0);
    await expect(card.getByRole('button', { name: 'Stornieren: Zweite Maßnahme' })).toHaveCount(0);

    // Service staff see only their assigned, not cancelled follow-up and cannot open the manager page.
    const { context, page: servicePage } = await signInAsService(browser);
    await servicePage.goto('/service/follow-ups');
    await expect(servicePage.getByRole('heading', { name: 'Maßnahmen', level: 1 })).toBeVisible();
    await expect(
        servicePage.getByText('Aufgaben aus dem Gästefeedback, die dir zugewiesen sind.'),
    ).toBeVisible();
    await expect(servicePage.getByRole('link', { name: 'Maßnahmen', exact: true })).toBeVisible();
    await expect(servicePage.getByRole('link', { name: 'Feedback', exact: true })).toHaveCount(0);
    await expect(servicePage.getByRole('article')).toHaveCount(1);
    const assigned = servicePage.getByRole('article');
    await expect(assigned).toContainText('Gast zurückrufen und Koch fragen');
    await expect(assigned).toContainText('In Arbeit');
    await expect(assigned).toContainText('Tisch 1 · 2 / 5');
    await expect(assigned).toContainText('Lange Wartezeit beim Nachtisch');
    await expect(assigned).not.toContainText('Zweite Maßnahme');
    await expectNoAccessibilityViolations(servicePage);

    await servicePage.goto('/admin/feedback');
    await expect(servicePage).toHaveURL(/\/no-access$/);
    await expect(servicePage.getByRole('heading', { name: 'Keine Berechtigung' })).toBeVisible();
    expect((await servicePage.request.get('/api/service/feedback')).status()).toBe(403);
    expect((await servicePage.request.get('/api/service/follow-ups/assignees')).status()).toBe(403);
    expect((await servicePage.request.get('/api/service/follow-ups')).status()).toBe(200);
    await context.close();
});

test('feedback and follow-up views fit small and large screens', async ({ page, browser }) => {
    const feedback = await createFeedback(
        page.request,
        TABLE_ONE,
        3,
        'Lange Wartezeit. ' + 'x'.repeat(180),
    );
    const assignees: { id: string; name: string }[] = await (
        await page.request.get('/api/service/follow-ups/assignees')
    ).json();
    const demoService = assignees.find((assignee) => assignee.name === 'Demo Service');
    expect(demoService).toBeTruthy();
    const seeded = await page.request.post(`/api/service/feedback/${feedback.id}/follow-ups`, {
        headers: { 'X-XSRF-TOKEN': E2E_CSRF_TOKEN },
        data: {
            assigneeId: demoService!.id,
            note: `Rückruf: ${'y'.repeat(140)}`,
            status: 'OPEN',
            dueDate: '2026-12-30',
        },
    });
    expect(seeded.status()).toBe(201);

    const sizes = [
        { width: 1280, height: 900 },
        { width: 1024, height: 768 },
        { width: 768, height: 1024 },
        { width: 390, height: 844 },
        { width: 360, height: 740 },
        { width: 320, height: 568 },
    ];

    await page.goto('/admin/feedback');
    await expect(page.getByRole('article')).toHaveCount(1);
    for (const size of sizes) {
        await page.setViewportSize(size);
        await expectToFitScreen(page);
    }
    await page.setViewportSize(sizes[0]);
    await expectNoAccessibilityViolations(page);
    await expectTouchTargets(page);

    await page.setViewportSize({ width: 320, height: 568 });
    await page.getByRole('button', { name: 'Maßnahme anlegen: Tisch 1, 3 von 5' }).click();
    await expect(page.getByRole('form', { name: 'Maßnahme' })).toBeVisible();
    await expectToFitScreen(page);
    await expectTouchTargets(page);
    await expectNoAccessibilityViolations(page);
    await page.getByRole('button', { name: 'Schließen', exact: true }).click();

    const { context, page: servicePage } = await signInAsService(browser);
    await servicePage.goto('/service/follow-ups');
    await expect(servicePage.getByRole('article')).toHaveCount(1);
    for (const size of sizes) {
        await servicePage.setViewportSize(size);
        await expectToFitScreen(servicePage);
    }
    await servicePage.setViewportSize({ width: 390, height: 844 });
    await expectNoAccessibilityViolations(servicePage);
    await expectTouchTargets(servicePage);
    await context.close();
});
