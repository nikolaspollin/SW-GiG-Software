import AxeBuilder from '@axe-core/playwright';
import { expect, test } from '@playwright/test';

test('manager builds a room with tables, searches them and retires both', async ({ page }) => {
    await page.goto('/');
    await page.getByRole('link', { name: 'Räume' }).click();
    await expect(page.getByRole('heading', { name: 'Räume und Tische' })).toBeVisible();
    expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);

    // Create a room.
    const roomForm = page.getByRole('form', { name: 'Raumdaten' });
    await page.getByRole('button', { name: 'Neuer Raum' }).click();
    await expect(page.getByRole('heading', { name: 'Raum anlegen' })).toBeFocused();
    await roomForm.getByLabel('Name').fill('Wintergarten');
    await roomForm.getByLabel('Beschreibung (optional)').fill('Glasanbau hinten');
    expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);
    await roomForm.getByRole('button', { name: 'Raum speichern' }).click();
    const roomList = page.getByRole('region', { name: 'Räume' });
    const tableList = page.getByRole('region', { name: 'Tische' });
    const roomCard = roomList.getByRole('article').filter({ hasText: 'Wintergarten' });
    await expect(roomCard).toContainText('0 aktive Tische');

    // Create two tables in it; labels are unique per room regardless of case.
    const tableForm = page.getByRole('form', { name: 'Tischdaten' });
    for (const [label, seats] of [['W1', '2'], ['W2', '6']]) {
        await page.getByRole('button', { name: 'Neuer Tisch' }).click();
        await tableForm.getByLabel('Raum').selectOption({ label: 'Wintergarten' });
        await tableForm.getByLabel('Bezeichnung').fill(label);
        await tableForm.getByLabel('Plätze').fill(seats);
        await tableForm.getByRole('button', { name: 'Tisch speichern' }).click();
        await expect(page.getByRole('status')).toHaveText('Tisch gespeichert.');
    }
    await expect(roomCard).toContainText('2 aktive Tische');

    await page.getByRole('button', { name: 'Neuer Tisch' }).click();
    await tableForm.getByLabel('Raum').selectOption({ label: 'Wintergarten' });
    await tableForm.getByLabel('Bezeichnung').fill('w1');
    await tableForm.getByRole('button', { name: 'Tisch speichern' }).click();
    await expect(page.getByRole('alert')).toContainText('schon einen Tisch mit dieser Bezeichnung');
    await tableForm.getByRole('button', { name: 'Schließen' }).click();

    // Search the room's tables with at least 4 seats.
    await page.locator('#table-filter-room').selectOption({ label: 'Wintergarten' });
    await page.locator('#table-filter-capacity').fill('4');
    await page.getByRole('button', { name: 'Suchen' }).click();
    const tableCards = tableList.getByRole('article');
    await expect(tableCards).toHaveCount(1);
    await expect(tableCards.first()).toContainText('W2');

    // A room with active tables cannot be retired.
    await roomCard.getByRole('button', { name: 'Wintergarten stilllegen' }).click();
    const roomDialog = page.getByRole('dialog', { name: 'Raum stilllegen?' });
    await roomDialog.getByRole('button', { name: 'Stilllegen' }).click();
    await expect(roomDialog.getByRole('alert')).toContainText('Lege zuerst alle Tische des Raums still');
    await roomDialog.getByRole('button', { name: 'Abbrechen' }).click();

    // Retire both tables, then the room.
    await page.getByRole('button', { name: 'Tische von Wintergarten anzeigen' }).click();
    for (const label of ['W1', 'W2']) {
        await page.getByRole('button', { name: `${label} in Wintergarten stilllegen` }).click();
        const dialog = page.getByRole('dialog', { name: 'Tisch stilllegen?' });
        expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);
        await dialog.getByRole('button', { name: 'Stilllegen' }).click();
        await expect(dialog).toBeHidden();
    }
    await expect(roomCard).toContainText('0 aktive Tische');

    await roomCard.getByRole('button', { name: 'Wintergarten stilllegen' }).click();
    await page.getByRole('dialog', { name: 'Raum stilllegen?' }).getByRole('button', { name: 'Stilllegen' }).click();
    await expect(roomCard.getByText('Stillgelegt', { exact: true })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Wintergarten stilllegen' })).toHaveCount(0);

    await page.setViewportSize({ width: 390, height: 844 });
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(
        390,
    );
});
