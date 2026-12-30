import { randomUUID } from 'node:crypto';
import AxeBuilder from '@axe-core/playwright';
import { expect, test, type APIRequestContext } from '@playwright/test';
import type { CategoryResponse } from '../src/app/categories/api/category-models';
import type { ProductRequest } from '../src/app/products/api/product-models';

async function createCategory(request: APIRequestContext, suffix: string) {
    const response = await request.post('/api/categories', {
        data: {
            displayName: `Getränke ${suffix}`,
            internalName: `product-drinks-${suffix}`,
            lifecycleStatus: 'ACTIVE',
        },
    });

    await expect(response).toBeOK();
    return (await response.json()) as CategoryResponse;
}

// Create, update and archive a product through the UI, then open its category's product list.
test('manager maintains a product and sees it in its category', async ({ page, request }) => {
    const suffix = randomUUID().slice(0, 8);
    const category = await createCategory(request, suffix);
    const name = `Cappuccino ${suffix}`;
    const renamed = `Cappuccino mit Hafermilch ${suffix}`;
    const productCard = (name: string) =>
        page.getByRole('article').filter({
            has: page.getByRole('heading', { name, exact: true }),
        });

    // Keep the new and renamed product on the same filtered page.
    await page.goto('/admin/products');
    await page.getByRole('searchbox', { name: 'Name', exact: true }).fill(suffix);
    await page.getByRole('button', { name: 'Suchen', exact: true }).click();

    // Open the product editor.
    await page.getByRole('button', { name: 'Neues Produkt', exact: true }).click();

    // Save a draft with a category, a fixed price and its own extra.
    const editor = page.locator('app-product-editor');
    const save = editor.getByRole('button', { name: 'Produkt speichern', exact: true });
    await editor.getByLabel('Name', { exact: true }).fill(name);
    await editor.getByLabel('Kategorie', { exact: true }).selectOption(category.id);
    await editor.getByLabel('Preis (€)', { exact: true }).fill('3.25');
    await editor.getByRole('button', { name: 'Extra hinzufügen', exact: true }).click();
    await editor.getByLabel('Name des Extras', { exact: true }).fill('Zimt');
    await editor.getByLabel('Aufpreis (€)', { exact: true }).fill('0.60');
    expect((await new AxeBuilder({ page }).analyze()).violations).toEqual([]);
    await save.click();

    const draft = productCard(name);
    await expect(draft.getByText('Entwurf', { exact: true })).toBeVisible();
    await expect(draft.getByText(category.displayName, { exact: true })).toBeVisible();
    await expect(draft).toContainText('3,25');
    await expect(draft).toContainText('Verfügbar');

    // Rename and activate the draft before archiving it.
    await draft.getByRole('button', { name: /bearbeiten/ }).click();
    await expect(editor.getByLabel('Name des Extras', { exact: true })).toHaveValue('Zimt');
    await editor.getByLabel('Name', { exact: true }).fill(renamed);
    await editor.getByLabel('Status', { exact: true }).selectOption('ACTIVE');
    await save.click();

    const updated = productCard(renamed);
    await expect(updated.getByText('Aktiv', { exact: true })).toBeVisible();

    // Archive the product.
    await updated.getByRole('button', { name: /löschen/ }).click();
    const dialog = page.getByRole('dialog', { name: 'Produkt löschen?', exact: true });
    await dialog.getByRole('button', { name: 'Produkt löschen', exact: true }).click();

    await expect(updated.getByText('Archiviert', { exact: true })).toBeVisible();
    await expect(updated.getByRole('button', { name: /bearbeiten|löschen/ })).toHaveCount(0);

    // The category page loads the saved product and its archive status on demand.
    await page.getByRole('link', { name: 'Kategorien', exact: true }).click();

    const categoryCard = page.getByRole('article').filter({
        has: page.getByRole('heading', { name: category.displayName, exact: true }),
    });
    await categoryCard.getByText('Zugeordnete Produkte', { exact: true }).click();
    await expect(categoryCard.getByRole('listitem')).toHaveText(`${renamed} (archiviert)`);
});

// Filter a catalog with two pages of matches and browse both pages through the real API.
test('manager searches and pages through matching products', async ({ page, request }) => {
    const suffix = randomUUID().slice(0, 8);
    const category = await createCategory(request, suffix);
    const prefix = `Cappuccino ${suffix}`;
    const pageSize = 20;
    const matches = pageSize + 1;

    const createProduct = async (
        product: Pick<ProductRequest, 'name' | 'lifecycleStatus' | 'available'>,
    ) => {
        const response = await request.post('/api/products', {
            data: { ...product, price: 2, categoryId: category.id },
        });
        await expect(response).toBeOK();
    };

    // Add enough matching products for a second page and one near match per filter.
    for (let number = 1; number <= matches; number++) {
        await createProduct({
            name: `${prefix} ${String(number).padStart(2, '0')}`,
            lifecycleStatus: 'ACTIVE',
            available: false,
        });
    }

    await createProduct({
        name: `Espresso ${suffix}`,
        lifecycleStatus: 'ACTIVE',
        available: false,
    });
    await createProduct({ name: `${prefix} Entwurf`, lifecycleStatus: 'DRAFT', available: false });
    await createProduct({
        name: `${prefix} Verfügbar`,
        lifecycleStatus: 'ACTIVE',
        available: true,
    });

    // Search for active, sold-out products with the matching name.
    await page.goto('/admin/products');
    const list = page.getByRole('region', { name: 'Bestehende Produkte', exact: true });
    await list.getByRole('searchbox', { name: 'Name', exact: true }).fill(prefix);
    await list.getByRole('combobox', { name: 'Status', exact: true }).selectOption('ACTIVE');
    await list.getByRole('combobox', { name: 'Verfügbarkeit', exact: true }).selectOption('false');
    await list.getByRole('button', { name: 'Suchen', exact: true }).click();

    // Check correct pagination response.
    const names = list.getByRole('heading', { level: 3 });
    const pagination = list.getByRole('navigation', { name: 'Seiten der Produktliste' });
    await expect(list.getByLabel(`${matches} Produkte gefunden`, { exact: true })).toBeVisible();
    await expect(pagination).toContainText('Seite 1 von 2');
    await expect(names).toHaveCount(pageSize);

    // The final page contains the last matching product. Going back restores the first page.
    const next = pagination.getByRole('button', { name: 'Weiter', exact: true });
    await next.click();
    await expect(pagination).toContainText('Seite 2 von 2');
    await expect(names).toHaveText([`${prefix} ${matches}`]);
    await expect(next).toBeDisabled();

    pagination.getByRole('button', { name: 'Zurück', exact: true }).click();
    await expect(names).toHaveCount(pageSize);
    await expect(names.first()).toHaveText(`${prefix} 01`);

    // Making a product available removes it from the sold-out results and updates the count.
    await list.getByRole('button', { name: `Als verfügbar markieren – ${prefix} 01`, exact: true }).click();
    await expect(names.first()).toHaveText(`${prefix} 02`);
    await expect(list.getByLabel(`${matches - 1} Produkte gefunden`, { exact: true })).toBeVisible();
});
