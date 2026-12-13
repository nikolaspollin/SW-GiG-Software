import { randomUUID } from 'node:crypto';
import AxeBuilder from '@axe-core/playwright';
import { expect, test } from '@playwright/test';
import type { CategoryResponse } from '../src/app/categories/api/category-models';
import type { MenuResponse } from '../src/app/menus/api/menu-models';

// Assign two categories to an overnight menu and recover from a position conflict.
// Then edit and remove a link and verify the reverse lookup on the category page.
test('manager adds, edits and removes category assignments', async ({ page, request }) => {
    // Prepare the menu through the API. Unique names keep these fixtures separate from other tests.
    const suffix = randomUUID().slice(0, 8);
    const menuName = `Nachtkarte ${suffix}`;
    const menuResponse = await request.post('/api/menus', {
        data: {
            name: menuName,
            lifecycleStatus: 'DRAFT',
            servingDays: { regularDays: ['FRIDAY'] },
            servingTimeWindow: { startTime: '18:00', endTime: '02:00' },
        },
    });
    await expect(menuResponse).toBeOK();

    const menu: MenuResponse = await menuResponse.json();
    const assignmentsUrl = `/api/menus/${menu.id}/categories`;

    // Register the listener before a click so it catches the response for this menu and method.
    const waitForAssignments = (method: 'GET' | 'POST') =>
        page.waitForResponse(
            (response) =>
                response.request().method() === method &&
                new URL(response.url()).pathname === assignmentsUrl,
        );

    // Create two standalone categories that can be selected in the editor.
    const drinksResponse = await request.post('/api/categories', {
        data: {
            displayName: `Nachtgetränke ${suffix}`,
            internalName: `night-drinks-${suffix}`,
            lifecycleStatus: 'DRAFT',
        },
    });
    await expect(drinksResponse).toBeOK();
    const drinks: CategoryResponse = await drinksResponse.json();

    const dessertsResponse = await request.post('/api/categories', {
        data: {
            displayName: `Desserts ${suffix}`,
            internalName: `desserts-${suffix}`,
            lifecycleStatus: 'DRAFT',
        },
    });
    await expect(dessertsResponse).toBeOK();
    const desserts: CategoryResponse = await dessertsResponse.json();

    const drinksLabel = `${drinks.displayName} (${drinks.internalName})`;
    const dessertsLabel = `${desserts.displayName} (${desserts.internalName})`;

    // Keep the menu card's category list open to verify it updates after each change.
    await page.goto('/admin/menus');

    const card = page.getByRole('article').filter({
        has: page.getByRole('heading', { name: menuName, exact: true }),
    });
    const summary = card.locator('details');
    await summary.locator('summary').click();
    await card.getByRole('button', { name: /zuordnungen verwalten/i }).click();

    const editor = page.locator('app-menu-category-editor');
    await editor.getByRole('checkbox', { name: drinksLabel, exact: true }).check();
    await editor.getByRole('checkbox', { name: dessertsLabel, exact: true }).check();

    // Give drinks an overnight window and use the same position for both categories deliberately.
    const drinksFields = editor.getByRole('group', { name: drinksLabel, exact: true });
    const drinksPosition = drinksFields.getByLabel('Position', { exact: true });
    const drinksStart = drinksFields.getByLabel('Beginn', { exact: true });

    await drinksPosition.fill('2');
    await drinksStart.fill('23:30');
    await drinksFields.getByLabel('Ende', { exact: true }).fill('01:00');
    await editor
        .getByRole('group', { name: dessertsLabel, exact: true })
        .getByLabel('Position', { exact: true })
        .fill('2');

    // Check accessibility with the batch form visible.
    expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);

    // Expect a backend conflict and verify that the draft remains available for correction.
    const addButton = editor.getByRole('button', { name: 'Kategorien hinzufügen', exact: true });
    const rejected = waitForAssignments('POST');
    await addButton.click();

    expect((await rejected).status()).toBe(409);
    await expect(editor.getByRole('alert')).toContainText('bereits belegt');
    await expect(drinksPosition).toHaveValue('2');
    await expect(drinksStart).toHaveValue('23:30');

    // Correct the position and wait for both the batch save and the follow-up GET.
    await drinksPosition.fill('4');
    const batch = waitForAssignments('POST');
    const refresh = waitForAssignments('GET');
    await addButton.click();

    // Check the batch request and response, then verify the order on the refreshed card.
    const added = await batch;
    expect(added.status()).toBe(201);
    expect(added.request().postDataJSON()).toHaveLength(2);
    expect((await refresh).ok()).toBe(true);
    await expect(summary.locator('li')).toHaveText([desserts.displayName, drinks.displayName]);

    // Edit the saved assignment and use a free position to reorder the card.
    await editor
        .getByRole('button', { name: `Zuordnung ${drinksLabel} bearbeiten`, exact: true })
        .click();

    const edit = editor.getByRole('form', { name: 'Zuordnung bearbeiten', exact: true });
    await edit.getByLabel('Position', { exact: true }).fill('1');
    await edit.getByLabel('Beginn', { exact: true }).fill('23:15');

    // Listen for the PUT on the individual assignment endpoint.
    const update = page.waitForResponse(
        (response) =>
            response.request().method() === 'PUT' &&
            new URL(response.url()).pathname.startsWith(`${assignmentsUrl}/`),
    );
    await edit.getByRole('button', { name: 'Zuordnung speichern', exact: true }).click();

    // Check that the selected category kept its ID and received the new position and start time.
    const updated = await update;
    expect(updated.status()).toBe(200);
    expect(await updated.json()).toMatchObject({
        category: { id: drinks.id },
        displayOrder: 1,
        servingTimeWindow: { startTime: '23:15:00', endTime: '01:00:00' },
    });
    await expect(summary.locator('li')).toHaveText([drinks.displayName, desserts.displayName]);

    // Check that the removal confirmation names the selected category and passes the accessibility scan.
    await editor
        .getByRole('button', { name: `Zuordnung ${dessertsLabel} entfernen`, exact: true })
        .click();

    const dialog = page.getByRole('dialog');
    await expect(dialog).toContainText(desserts.displayName);
    expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);

    // Confirm removal and check the remaining assignment on the menu card.
    await dialog.getByRole('button', { name: 'Zuordnung entfernen', exact: true }).click();
    await expect(dialog).not.toBeVisible();
    await expect(summary.locator('li')).toHaveText([drinks.displayName]);

    // The detached category still exists. The other category lists this menu under "Verwendet in".
    await page.getByRole('link', { name: 'Kategorien', exact: true }).click();
    await expect(
        page.getByRole('heading', { name: desserts.displayName, exact: true }),
    ).toBeVisible();

    const drinksCard = page.getByRole('article').filter({
        has: page.getByRole('heading', { name: drinks.displayName, exact: true }),
    });
    await drinksCard.getByText('Verwendet in', { exact: true }).click();
    await expect(drinksCard.getByText(menuName, { exact: true })).toBeVisible();
});
