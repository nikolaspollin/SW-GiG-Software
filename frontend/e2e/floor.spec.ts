import AxeBuilder from '@axe-core/playwright';
import { expect, test, type Page } from '@playwright/test';
import { randomUUID } from 'node:crypto';

const E2E_CSRF_TOKEN = 'e2e-csrf-token';
const SIZES = [
    { width: 1280, height: 900 },
    { width: 1024, height: 768 },
    { width: 768, height: 1024 },
    { width: 390, height: 844 },
    { width: 360, height: 740 },
    { width: 320, height: 568 },
];

async function expectNoAccessibilityViolations(page: Page) {
    expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);
}

/** Checks every width for horizontal scrolling and for controls that are too small to tap. */
async function expectToFitAllScreens(page: Page) {
    for (const size of SIZES) {
        await page.setViewportSize(size);
        const problems = await page.evaluate(() => {
            const found: string[] = [];
            if (document.documentElement.scrollWidth > window.innerWidth) {
                found.push(`page is ${document.documentElement.scrollWidth}px wide`);
            }
            const controls = 'main button, main select, main input:not([type="checkbox"]), main textarea, main .check';
            for (const control of document.querySelectorAll(controls)) {
                const box = control.getBoundingClientRect();
                if (box.height === 0) continue;
                const name = control.getAttribute('aria-label') ?? (control.id || control.textContent?.trim());
                if (Math.round(box.height) < 44) found.push(`${name} is ${box.height}px high`);
                if (box.left < 0 || box.right > window.innerWidth) found.push(`${name} is cut off`);
            }
            return found;
        });
        expect(problems, `at ${size.width}px`).toEqual([]);
    }
    await page.setViewportSize(SIZES[0]);
}

/** Creates a room with tables over the API, for tests that are not about the forms. */
async function createRoom(page: Page, name: string, labels: string[]) {
    const headers = { 'X-XSRF-TOKEN': E2E_CSRF_TOKEN };
    const room = await page.request.post('/api/rooms', {
        headers,
        data: { name, description: 'Mit Blick auf den Garten', active: true },
    });
    expect(room.status()).toBe(201);
    const { id } = await room.json();
    for (const label of labels) {
        const table = await page.request.post(`/api/rooms/${id}/tables`, {
            headers,
            data: { label, capacity: 4, active: true },
        });
        expect(table.status()).toBe(201);
    }
}

test('manager builds a room with tables, searches them and retires both', async ({ page }) => {
    // Unique, so the test also passes on a server that still has data from an earlier run.
    const roomName = `Wintergarten ${randomUUID().slice(0, 8)}`;
    await page.goto('/');
    await page.getByRole('link', { name: 'Räume' }).click();
    await expect(page.getByRole('heading', { name: 'Räume und Tische' })).toBeVisible();
    await expectNoAccessibilityViolations(page);

    // Create a room.
    const roomForm = page.getByRole('form', { name: 'Raumdaten' });
    await page.getByRole('button', { name: 'Neuer Raum' }).click();
    await expect(page.getByRole('heading', { name: 'Raum anlegen' })).toBeFocused();
    await roomForm.getByLabel('Name').fill(roomName);
    await roomForm.getByLabel('Beschreibung (optional)').fill('Glasanbau hinten');
    await expectNoAccessibilityViolations(page);
    await roomForm.getByRole('button', { name: 'Raum speichern' }).click();
    const roomList = page.getByRole('region', { name: 'Räume' });
    const tableList = page.getByRole('region', { name: 'Tische' });
    const roomCard = roomList.getByRole('article').filter({ hasText: roomName });
    await expect(roomCard).toContainText('0 aktive Tische');

    // Create two tables in it; labels are unique per room regardless of case.
    const tableForm = page.getByRole('form', { name: 'Tischdaten' });
    for (const [label, seats] of [['W1', '2'], ['W2', '6']]) {
        await page.getByRole('button', { name: 'Neuer Tisch' }).click();
        await tableForm.getByLabel('Raum').selectOption({ label: roomName });
        await tableForm.getByLabel('Bezeichnung').fill(label);
        await tableForm.getByLabel('Plätze').fill(seats);
        await tableForm.getByRole('button', { name: 'Tisch speichern' }).click();
        await expect(page.getByRole('status')).toHaveText('Tisch gespeichert.');
    }
    await expect(roomCard).toContainText('2 aktive Tische');

    await page.getByRole('button', { name: 'Neuer Tisch' }).click();
    await tableForm.getByLabel('Raum').selectOption({ label: roomName });
    await tableForm.getByLabel('Bezeichnung').fill('w1');
    await tableForm.getByRole('button', { name: 'Tisch speichern' }).click();
    await expect(page.getByRole('alert')).toContainText('schon einen Tisch mit dieser Bezeichnung');
    await tableForm.getByRole('button', { name: 'Schließen' }).click();

    // Search the room's tables with at least 4 seats.
    await page.locator('#table-filter-room').selectOption({ label: roomName });
    await page.locator('#table-filter-capacity').fill('4');
    await page.getByRole('button', { name: 'Suchen' }).click();
    const tableCards = tableList.getByRole('article');
    await expect(tableCards).toHaveCount(1);
    await expect(tableCards.first()).toContainText('W2');

    // A room with active tables cannot be retired.
    await roomCard.getByRole('button', { name: `${roomName} stilllegen` }).click();
    const roomDialog = page.getByRole('dialog', { name: 'Raum stilllegen?' });
    await roomDialog.getByRole('button', { name: 'Stilllegen' }).click();
    await expect(roomDialog.getByRole('alert')).toContainText('Lege zuerst alle Tische des Raums still');
    await roomDialog.getByRole('button', { name: 'Abbrechen' }).click();

    // Retire both tables, then the room.
    await page.getByRole('button', { name: `Tische von ${roomName} anzeigen` }).click();
    for (const label of ['W1', 'W2']) {
        await page.getByRole('button', { name: `${label} in ${roomName} stilllegen` }).click();
        const dialog = page.getByRole('dialog', { name: 'Tisch stilllegen?' });
        await expectNoAccessibilityViolations(page);
        await dialog.getByRole('button', { name: 'Stilllegen' }).click();
        await expect(dialog).toBeHidden();
    }
    await expect(roomCard).toContainText('0 aktive Tische');

    await roomCard.getByRole('button', { name: `${roomName} stilllegen` }).click();
    await page.getByRole('dialog', { name: 'Raum stilllegen?' }).getByRole('button', { name: 'Stilllegen' }).click();
    await expect(roomCard.getByText('Stillgelegt', { exact: true })).toBeVisible();
    await expect(page.getByRole('button', { name: `${roomName} stilllegen` })).toHaveCount(0);
});

test('manager edits a room and a table', async ({ page }) => {
    const suffix = randomUUID().slice(0, 8);
    const oldName = `Empore ${suffix}`;
    const newName = `Galerie ${suffix}`;
    await createRoom(page, oldName, ['G1', 'G2']);
    await page.goto('/admin/floor');

    // The form starts with the saved values and the room list shows the new ones.
    await page.getByRole('button', { name: `${oldName} bearbeiten`, exact: true }).click();
    const roomForm = page.getByRole('form', { name: 'Raumdaten' });
    await expect(page.getByRole('heading', { name: 'Raum bearbeiten' })).toBeFocused();
    await expect(roomForm.getByLabel('Name')).toHaveValue(oldName);
    await roomForm.getByLabel('Name').fill(newName);
    await roomForm.getByRole('button', { name: 'Raum speichern' }).click();
    await expect(page.getByRole('status')).toHaveText('Raum gespeichert.');
    await expect(page.getByRole('button', { name: `${newName} bearbeiten`, exact: true })).toBeFocused();
    await expect(page.getByRole('heading', { name: oldName })).toHaveCount(0);

    // A label that another table of the room uses is refused, a new one is saved.
    await page.getByRole('button', { name: `Tische von ${newName} anzeigen` }).click();
    await page.getByRole('button', { name: `G1 in ${newName} bearbeiten` }).click();
    const tableForm = page.getByRole('form', { name: 'Tischdaten' });
    await expect(page.getByRole('heading', { name: 'Tisch bearbeiten' })).toBeFocused();
    await expect(tableForm).toContainText(`Raum: ${newName}`);
    await tableForm.getByLabel('Bezeichnung').fill('g2');
    await tableForm.getByRole('button', { name: 'Tisch speichern' }).click();
    await expect(page.getByRole('alert')).toContainText('schon einen Tisch mit dieser Bezeichnung');
    await tableForm.getByLabel('Bezeichnung').fill('G3');
    await tableForm.getByLabel('Plätze').fill('8');
    await tableForm.getByRole('button', { name: 'Tisch speichern' }).click();
    await expect(page.getByRole('status')).toHaveText('Tisch gespeichert.');

    const card = page.getByRole('region', { name: 'Tische' }).getByRole('article').filter({ hasText: 'G3' });
    await expect(card).toContainText('8');

    // Still there after a reload, so the changes were saved and not only shown.
    await page.reload();
    await page.getByRole('button', { name: `Tische von ${newName} anzeigen` }).click();
    await expect(card).toContainText('8');
});

test('retiring the only table on the last page shows the page before', async ({ page }) => {
    const roomName = `Festsaal ${randomUUID().slice(0, 8)}`;
    // One table more than fits on a page.
    const labels = Array.from({ length: 21 }, (_, index) => `F${String(index + 1).padStart(2, '0')}`);
    await createRoom(page, roomName, labels);
    await page.goto('/admin/floor');
    await page.locator('#table-filter-room').selectOption({ label: roomName });
    await page.locator('#table-filter-active').selectOption({ label: 'Aktiv' });
    await page.getByRole('button', { name: 'Suchen' }).click();

    const tableCards = page.getByRole('region', { name: 'Tische' }).getByRole('article');
    const paging = page.getByRole('navigation', { name: 'Seiten der Tischliste' });
    await expect(paging).toContainText('Seite 1 von 2');
    await expect(tableCards).toHaveCount(20);
    await paging.getByRole('button', { name: 'Weiter' }).click();
    await expect(paging).toContainText('Seite 2 von 2');
    await expect(tableCards).toHaveCount(1);

    await page.getByRole('button', { name: `F21 in ${roomName} stilllegen` }).click();
    await page.getByRole('dialog', { name: 'Tisch stilllegen?' }).getByRole('button', { name: 'Stilllegen' }).click();

    // The dialog has its own status line while it is closing.
    await expect(page.locator('.status-message')).toHaveText('„F21“ wurde stillgelegt.');
    await expect(tableCards).toHaveCount(20);
    await expect(paging).toHaveCount(0);
});

test('rooms and tables stay usable and accessible on every screen size', async ({ page }) => {
    // The longest allowed name and label are the hardest to fit.
    const roomName = `Raum ${randomUUID()}`.padEnd(80, 'x');
    const label = 'T'.repeat(20);
    await createRoom(page, roomName, [label]);
    await page.goto('/admin/floor');
    await page.getByRole('button', { name: `Tische von ${roomName} anzeigen` }).click();
    await expect(page.getByRole('region', { name: 'Tische' }).getByRole('article')).toHaveCount(1);
    await expectToFitAllScreens(page);
    await expectNoAccessibilityViolations(page);

    await page.getByRole('button', { name: `${roomName} bearbeiten`, exact: true }).click();
    await expect(page.getByRole('form', { name: 'Raumdaten' })).toBeVisible();
    await expectToFitAllScreens(page);
    await expectNoAccessibilityViolations(page);

    await page.getByRole('button', { name: 'Neuer Tisch' }).click();
    const tableForm = page.getByRole('form', { name: 'Tischdaten' });
    await expect(tableForm).toBeVisible();
    // Also with the validation messages.
    await tableForm.getByLabel('Plätze').fill('0');
    await expect(tableForm).toContainText('Ein Tisch hat 1 bis 20 Plätze.');
    await expectToFitAllScreens(page);
    await expectNoAccessibilityViolations(page);
    await tableForm.getByRole('button', { name: 'Schließen' }).click();

    for (const [button, title] of [
        [`${roomName} stilllegen`, 'Raum stilllegen?'],
        [`${label} in ${roomName} stilllegen`, 'Tisch stilllegen?'],
    ]) {
        await page.getByRole('button', { name: button, exact: true }).click();
        const dialog = page.getByRole('dialog', { name: title });
        await expect(dialog).toBeVisible();
        await expectToFitAllScreens(page);
        await page.setViewportSize({ width: 320, height: 568 });
        await expectNoAccessibilityViolations(page);
        await dialog.getByRole('button', { name: 'Abbrechen' }).click();
        await expect(dialog).toBeHidden();
    }
});
