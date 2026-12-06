import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import type { MenuResponse } from '../menus/api/menu-models';
import { CategoryResponse } from './api/category-models';
import { CategoryPage } from './category-page';

const category: CategoryResponse = {
    id: 'category-1',
    displayName: 'Getränke',
    internalName: 'drinks',
    lifecycleStatus: 'ACTIVE',
};

// Keep the real API service, editor and dialog
// Generic CRUD edge cases live in ManagementPage tests.
describe('CategoryPage integration', () => {
    let http: HttpTestingController;
    let fixture: ComponentFixture<CategoryPage>;
    let root: HTMLElement;

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [CategoryPage],
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });

        http = TestBed.inject(HttpTestingController);
        fixture = TestBed.createComponent(CategoryPage);
        root = fixture.nativeElement;
        fixture.detectChanges();

        // jsdom has no native modal behavior; focus and modality remain covered by browser tests.
        const dialog = root.querySelector('dialog')!;
        Object.defineProperties(dialog, {
            showModal: { value: () => dialog.setAttribute('open', ''), configurable: true },
            close: { value: () => dialog.removeAttribute('open'), configurable: true },
        });
    });

    afterEach(() => http.verify());

    async function settle() {
        await vi.waitFor(() => expect(fixture.componentInstance.busy()).toBe(false));
        fixture.detectChanges();
        await fixture.whenStable();
    }

    async function load(categories: CategoryResponse[] = [category]) {
        http.expectOne('/api/categories').flush(categories);
        await settle();
    }

    // Helper for getting ui button via its label
    function button(label: string, scope: ParentNode = root): HTMLButtonElement {
        const found = [...scope.querySelectorAll('button')].find(
            (item) => item.textContent?.trim() === label,
        );
        if (!found) throw new Error(`Missing button: ${label}`);
        return found;
    }

    // Notify Signal Forms through DOM events, as actual input fields do.
    function setValue(selector: string, value: string) {
        const input = root.querySelector<HTMLInputElement | HTMLSelectElement>(selector)!;
        input.value = value;
        input.dispatchEvent(new Event('input', { bubbles: true }));
        input.dispatchEvent(new Event('change', { bubbles: true }));
        fixture.detectChanges();
    }

    // Internal names and lifecycle labels remain visible
    // Archived categories offer no actions.
    it('shows category names and status in sorted order and keeps archives read-only', async () => {
        // Mock loaded categories
        await load([
            category,
            {
                id: 'archived',
                displayName: 'Desserts',
                internalName: 'desserts',
                lifecycleStatus: 'ARCHIVED',
            },
        ]);

        const [archived, active] = root.querySelectorAll('article');
        expect(archived.querySelector('h3')?.textContent).toBe('Desserts');
        expect(archived.querySelector('dd')?.textContent).toBe('desserts');
        expect(archived.querySelector('.badge')?.textContent).toBe('Archiviert');
        expect(archived.querySelector('button')).toBeNull();
        expect(active.querySelector('h3')?.textContent).toBe('Getränke');
        expect(active.querySelector('dd')?.textContent).toBe('drinks');
        expect(active.querySelector('.badge')?.textContent).toBe('Aktiv');
    });

    it('loads menu usage for an archived category on demand and lets the user retry', async () => {
        // Mock backend response categories & trigger actual page load
        await load([
            category,
            {
                id: 'archived',
                displayName: 'Desserts',
                internalName: 'desserts',
                lifecycleStatus: 'ARCHIVED',
            },
        ]);

        const [archived, active] = root.querySelectorAll('article');
        const url = '/api/categories/archived/menus';
        const disclosure = archived.querySelector('summary')!;

        http.expectNone(url);

        // Summary click triggers api request
        disclosure.click();
        const firstLoad = await vi.waitFor(() => {
            fixture.detectChanges();
            return http.expectOne(url);
        });
        expect(archived.textContent).toContain('Menüs werden geladen');

        // Internal server error path
        firstLoad.flush({}, { status: 500, statusText: 'Server Error' });
        await settle();
        expect(archived.querySelector('[role=alert]')?.textContent).toContain(
            'Die verwendenden Menüs konnten nicht geladen werden.',
        );

        // Retry after failed api request
        button('Erneut versuchen', archived).click();
        fixture.detectChanges();
        const menus: MenuResponse[] = [
            {
                id: 'menu-1',
                name: 'Abendkarte',
                lifecycleStatus: 'ARCHIVED',
                servingDays: { regularDays: ['FRIDAY'] },
                servingTimeWindow: { startTime: '18:00', endTime: '22:00' },
            },
        ];
        http.expectOne(url).flush(menus);
        await settle();

        expect(archived.querySelector('li')?.textContent).toContain('Abendkarte');
        expect(active.textContent).not.toContain('Abendkarte');
        http.expectNone('/api/categories/category-1/menus');
    });

    // Check feature wiring: show name conflicts, create from the real editor and archive via the dialog.
    it('connects the category editor and dialog to the API and displays concrete success messages', async () => {
        // Mock no categories
        await load([]);

        // Build category manually
        button('Neue Kategorie').click();
        fixture.detectChanges();
        setValue('#category-display-name', 'Getränke');
        setValue('#category-internal-name', 'drinks');
        button('Kategorie speichern').click();

        // Create category path
        const create = http.expectOne('/api/categories');
        expect(create.request.method).toBe('POST');
        expect(create.request.body).toEqual({
            displayName: 'Getränke',
            internalName: 'drinks',
            lifecycleStatus: 'DRAFT',
        });
        // Mock server failure
        create.flush(
            { detail: 'Category internal name already exists' },
            { status: 409, statusText: 'Conflict' },
        );
        await settle();
        expect(root.querySelector('app-category-editor [role=alert]')?.textContent).toContain(
            'bereits vergeben',
        );
        expect(root.querySelector<HTMLInputElement>('#category-internal-name')?.value).toBe(
            'drinks',
        );

        // Adjust category before submitting it
        setValue('#category-display-name', 'Kalte Getränke');
        setValue('#category-internal-name', 'cold-drinks');
        button('Kategorie speichern').click();

        const retry = http.expectOne('/api/categories');
        retry.flush({ ...retry.request.body, id: category.id });
        await settle();
        expect(root.querySelector('app-category-editor')).toBeNull();
        expect(root.querySelector('article h3')?.textContent).toBe('Kalte Getränke');
        expect(root.querySelector('article dd')?.textContent).toBe('cold-drinks');
        expect(root.querySelector('[role=status]')?.textContent?.trim()).toBe(
            'Die Kategorie „Kalte Getränke“ wurde gespeichert.',
        );

        // Delete category path
        button('Löschen').click();
        fixture.detectChanges();
        await fixture.whenStable();

        const dialog = root.querySelector('dialog')!;
        expect(dialog.open).toBe(true);

        button('Kategorie löschen', dialog).click();
        const deletion = http.expectOne('/api/categories/category-1');
        expect(deletion.request.method).toBe('DELETE');

        deletion.flush(null, { status: 204, statusText: 'No Content' });
        await settle();

        expect(dialog.open).toBe(false);
        expect(root.querySelector('article .badge')?.textContent).toBe('Archiviert');
        expect(root.querySelector('article button')).toBeNull();
        expect(root.querySelector('[role=status]')?.textContent?.trim()).toBe(
            'Die Kategorie „Kalte Getränke“ wurde gelöscht und als archiviert gekennzeichnet.',
        );
    });
});
