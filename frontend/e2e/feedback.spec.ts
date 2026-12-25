import AxeBuilder from '@axe-core/playwright';
import { APIRequestContext, expect, Page, test } from '@playwright/test';

test.use({ storageState: { cookies: [], origins: [] }, extraHTTPHeaders: {} });

const TABLE_ONE = 'demo-table-1';
const TABLE_TWO = 'demo-table-2';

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
    text?: string,
): Promise<CreatedFeedback> {
    const response = await request.post('/api/feedback', {
        headers: { Authorization: `Bearer ${table}` },
        data: text === undefined ? { rating } : { rating, text },
    });
    expect(response.status()).toBe(201);
    return response.json();
}

async function expectNoAccessibilityViolations(page: Page) {
    const results = await new AxeBuilder({ page }).analyze();
    expect(results.violations).toEqual([]);
}

test.beforeEach(async ({ request }) => {
    await clearFeedback(request, TABLE_ONE);
    await clearFeedback(request, TABLE_TWO);
});

test('guest creates, edits, reloads and deletes own feedback', async ({ page }) => {
    expect((await page.request.get('/api/auth/me')).status()).toBe(401);
    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto('/feedback#access=demo-table-1');
    await expect(page).toHaveURL(/\/feedback$/);
    await expect(page.getByRole('heading', { name: 'Your feedback', level: 1 })).toBeVisible();
    await expect(page.getByText('You have not left feedback for this visit yet.')).toBeVisible();

    await page.getByLabel('Rating (1-5)').fill('4');
    await page
        .getByLabel('Comment (optional, up to 1000 characters)')
        .fill('Very friendly service');
    await page.getByRole('button', { name: 'Send feedback', exact: true }).click();

    await expect(page.getByText('4 / 5')).toBeVisible();
    await expect(page.getByText('Very friendly service')).toBeVisible();
    await expect(page.getByRole('status')).toContainText('Thanks for your feedback!');
    await expect(page.getByLabel('Rating (1-5)')).toHaveValue('5');
    await expect(page.getByLabel('Comment (optional, up to 1000 characters)')).toHaveValue('');
    await expectNoAccessibilityViolations(page);

    await page.reload();
    await expect(page.getByText('Very friendly service')).toBeVisible();

    await page.getByRole('button', { name: 'Edit', exact: true }).click();
    await expect(page.getByLabel('Rating (1-5)')).toHaveValue('4');
    await page.getByLabel('Rating (1-5)').fill('5');
    await page.getByLabel('Comment (optional, up to 1000 characters)').fill('Even better');
    await page.getByRole('button', { name: 'Save changes', exact: true }).click();

    await expect(page.getByText('5 / 5')).toBeVisible();
    await expect(page.getByText('Even better')).toBeVisible();
    await expect(page.getByRole('status')).toContainText('Feedback updated.');
    await expectNoAccessibilityViolations(page);

    await page.getByRole('button', { name: 'Delete', exact: true }).click();
    await expect(page.getByRole('status')).toContainText('Feedback deleted.');
    await expect(page.getByText('You have not left feedback for this visit yet.')).toBeVisible();

    await page.reload();
    await expect(page.getByText('You have not left feedback for this visit yet.')).toBeVisible();
});

test('editing an entry deleted in another tab closes the editor', async ({ page, request }) => {
    await page.goto('/feedback#access=demo-table-1');
    await page.getByLabel('Rating (1-5)').fill('4');
    await page.getByLabel('Comment (optional, up to 1000 characters)').fill('First version');
    await page.getByRole('button', { name: 'Send feedback', exact: true }).click();
    await expect(page.getByText('First version')).toBeVisible();

    await page.getByRole('button', { name: 'Edit', exact: true }).click();
    await expect(page.getByRole('heading', { name: 'Edit your feedback' })).toBeVisible();

    const entries: CreatedFeedback[] = await (
        await request.get('/api/feedback/current', {
            headers: { Authorization: `Bearer ${TABLE_ONE}` },
        })
    ).json();
    const deleted = await request.delete(`/api/feedback/${entries[0].id}`, {
        headers: { Authorization: `Bearer ${TABLE_ONE}` },
    });
    expect(deleted.status()).toBe(204);

    await page.getByLabel('Rating (1-5)').fill('5');
    await page.getByRole('button', { name: 'Save changes', exact: true }).click();

    await expect(page.getByRole('status')).toContainText('This feedback was deleted.');
    await expect(page.getByRole('heading', { name: 'Leave feedback' })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Save changes', exact: true })).toHaveCount(0);
    await expect(page.getByText('First version')).toHaveCount(0);
    await expect(page.getByText('You have not left feedback for this visit yet.')).toBeVisible();
});

test('other tables cannot see or change feedback', async ({ page, request }) => {
    const entry = await createFeedback(request, TABLE_ONE, 2, 'Only for table one');

    const update = await request.put(`/api/feedback/${entry.id}`, {
        headers: { Authorization: `Bearer ${TABLE_TWO}` },
        data: { rating: 1, text: 'Changed by table two' },
    });
    expect(update.status()).toBe(404);
    const remove = await request.delete(`/api/feedback/${entry.id}`, {
        headers: { Authorization: `Bearer ${TABLE_TWO}` },
    });
    expect(remove.status()).toBe(404);

    await page.goto('/feedback#access=demo-table-2');
    await expect(page.getByText('You have not left feedback for this visit yet.')).toBeVisible();
    await expect(page.getByText('Only for table one')).toHaveCount(0);

    const ownEntries = await (
        await request.get('/api/feedback/current', {
            headers: { Authorization: `Bearer ${TABLE_ONE}` },
        })
    ).json();
    expect(ownEntries).toHaveLength(1);
    expect(ownEntries[0].text).toBe('Only for table one');
});

test('rating boundaries and a maximum length comment are shown correctly', async ({
    page,
    request,
}) => {
    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto('/feedback#access=demo-table-1');
    await page.getByLabel('Rating (1-5)').fill('1');
    await page.getByRole('button', { name: 'Send feedback', exact: true }).click();
    await expect(page.getByText('1 / 5')).toBeVisible();

    const longText = 'a'.repeat(1000);
    await createFeedback(request, TABLE_ONE, 5, longText);
    await page.reload();

    await expect(page.getByText('5 / 5')).toBeVisible();
    await expect(page.getByText(longText)).toBeVisible();
    await expect(page.locator('article')).toHaveCount(2);
    await expectNoAccessibilityViolations(page);
});

test('invalid and closed table access shows the server message', async ({ page }) => {
    await page.goto('/feedback#access=not-a-table');
    await expect(page.getByRole('alert')).toContainText('Invalid or expired guest access.');
    await expect(page.getByText('You have not left feedback for this visit yet.')).toHaveCount(0);

    await page.goto('/feedback#access=demo-closed-table');
    await expect(page.getByRole('alert')).toContainText('The dining session is closed.');
});
