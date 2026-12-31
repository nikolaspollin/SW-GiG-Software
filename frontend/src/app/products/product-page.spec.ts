import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import type { StaffRole } from '../auth/auth-models';
import { AuthService } from '../auth/auth-service';
import type { CategoryResponse } from '../categories/api/category-models';
import type { ProductPageResponse, ProductRequest, ProductResponse } from './api/product-models';
import { ProductEditor } from './editor/product-editor';
import { ProductPage } from './product-page';

const category: CategoryResponse = {
    id: 'drinks',
    displayName: 'Getränke',
    internalName: 'drinks',
    lifecycleStatus: 'ACTIVE',
    extras: [{ id: 'syrup', name: 'Vanillesirup', surcharge: 0.5, maximumQuantity: 2 }],
};

const milk = { id: 'milk', name: 'Milch' };

const coffee: ProductResponse = {
    id: 'coffee',
    name: 'Cappuccino',
    description: 'Mit Milchschaum',
    price: 3.25,
    lifecycleStatus: 'ACTIVE',
    available: false,
    category,
    allergens: [milk],
    extras: [{ id: 'shot', name: 'Espresso-Shot', surcharge: 1, maximumQuantity: 1 }],
};

describe('ProductPage integration', () => {
    let fixture: ComponentFixture<ProductPage>;
    let http: HttpTestingController;
    let root: HTMLElement;
    let role: StaffRole;

    beforeEach(() => {
        role = 'MANAGER';
        TestBed.configureTestingModule({
            imports: [ProductPage],
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                {
                    provide: AuthService,
                    useValue: { hasAnyRole: (roles: readonly StaffRole[]) => roles.includes(role) },
                },
            ],
        });

        http = TestBed.inject(HttpTestingController);
        fixture = TestBed.createComponent(ProductPage);
        root = fixture.nativeElement;
    });

    afterEach(() => http.verify());

    async function settle() {
        await vi.waitFor(() => expect(fixture.componentInstance.busy()).toBe(false));
        fixture.detectChanges();
        await fixture.whenStable();
    }

    function expectPage(number: number, filters = '') {
        return http.expectOne({ method: 'GET', url: `/api/products?page=${number}${filters}` });
    }

    function pageResponse(
        content: ProductResponse[],
        number = 0,
        totalElements = content.length,
    ): ProductPageResponse {
        return {
            content,
            page: { number, size: 20, totalElements, totalPages: Math.ceil(totalElements / 20) },
        };
    }

    // Product results and editor choices come from their respective APIs.
    async function load(products: ProductResponse[], totalElements = products.length) {
        fixture.detectChanges();
        expectPage(0).flush(pageResponse(products, 0, totalElements));

        const categoryRequest = await vi.waitFor(() =>
            http.expectOne({ method: 'GET', url: '/api/categories' }),
        );
        categoryRequest.flush([category]);
        http.expectOne({ method: 'GET', url: '/api/allergens' }).flush([milk]);

        await settle();
    }

    // The card shows the product's key attributes and archived items are read-only.
    it('shows product details and archived products', async () => {
        await load([
            coffee,
            { ...coffee, id: 'espresso', name: 'Espresso', lifecycleStatus: 'ARCHIVED' },
        ]);

        const [active, archived] = root.querySelectorAll('article');
        expect(active.querySelector('h3')?.textContent).toBe('Cappuccino');
        expect(active.textContent).toContain('Getränke');
        expect(active.textContent).toContain('3,25');
        expect(active.textContent).toContain('Ausverkauft');
        expect(active.textContent).toContain('Mit Milchschaum');
        expect(active.querySelector('app-allergen-pills')?.textContent).toContain('Milch');
        expect(archived.querySelector('.badge')?.textContent?.trim()).toBe('Archiviert');
        expect(archived.querySelector('button')).toBeNull();

        // Own and inherited extras appear under their respective labels.
        const ownExtras = active.querySelector('app-extra-list ul[aria-label="Eigene Extras"]');
        const inheritedExtras = active.querySelector(
            'app-extra-list ul[aria-label="Extras aus der Kategorie"]',
        );
        expect(ownExtras?.textContent).toContain('Espresso-Shot');
        expect(inheritedExtras?.textContent).toContain('Vanillesirup');
    });

    // Service staff get the active catalog, including sold-out products, with one action per card.
    it('lets service staff restore product availability', async () => {
        role = 'SERVICE';
        fixture.detectChanges();

        const activeOnly = '&lifecycleStatus=ACTIVE';
        expectPage(0, activeOnly).flush(pageResponse([coffee]));
        await settle();

        http.expectNone('/api/categories');
        http.expectNone('/api/allergens');
        expect(root.querySelector('.page-header button.primary')).toBeNull();
        expect(root.querySelector('app-allergen-pills')?.textContent).toContain('Milch');

        // The service view also shows both lists of extras.
        const [ownExtras, inheritedExtras] = root.querySelectorAll('article app-extra-list');
        expect(ownExtras?.textContent).toContain('Espresso-Shot');
        expect(inheritedExtras?.textContent).toContain('Vanillesirup');

        const [action] = root.querySelectorAll<HTMLButtonElement>('article button');
        expect(root.querySelectorAll('article button')).toHaveLength(1);
        expect(action.textContent?.trim()).toBe('Als verfügbar markieren');
        action.click();

        // The availability endpoint needs just the new state. The list reload keeps the active filter.
        const change = http.expectOne({ method: 'PUT', url: '/api/products/coffee/availability' });
        expect(change.request.body).toEqual({ available: true });
        change.flush(null);

        const refreshed = await vi.waitFor(() => expectPage(0, activeOnly));
        refreshed.flush(pageResponse([{ ...coffee, available: true }]));
        await settle();

        expect(root.querySelector('article button')?.textContent?.trim()).toBe('Als ausverkauft markieren');
    });

    // Submit all three filters on the first page, then reuse them while browsing results.
    it('applies filters from the first page and keeps them when paging', async () => {
        await load([coffee], 21);

        // Switch to next page.
        const next = root.querySelector<HTMLButtonElement>('.pagination button:last-child')!;
        next.click();

        expectPage(1).flush(pageResponse([coffee], 1, 21));
        await settle();
        expect(next.disabled).toBe(true);

        // Set all available filters.
        const filters = root.querySelector<HTMLFormElement>('.filters')!;
        const name = filters.querySelector<HTMLInputElement>('input[type=search]')!;
        const [status, availability] = filters.querySelectorAll('select');
        name.value = ' Capp ';
        name.dispatchEvent(new Event('input'));
        status.value = 'ACTIVE';
        status.dispatchEvent(new Event('input'));
        availability.value = 'false';
        availability.dispatchEvent(new Event('input'));
        filters.querySelector<HTMLButtonElement>('button[type=submit]')!.click();

        // The number of matches comes from the response metadata.
        const applied = '&name=Capp&lifecycleStatus=ACTIVE&available=false';
        expectPage(0, applied).flush(pageResponse([coffee], 0, 21));
        await settle();
        expect(root.querySelector('.count')?.textContent?.trim()).toBe('21');
        expect(root.querySelector('.pagination')?.textContent).toContain('Seite 1 von 2');

        // An unsubmitted search term does not affect the current results.
        name.value = 'Espresso';
        name.dispatchEvent(new Event('input'));
        next.click();

        const secondProduct = { ...coffee, id: 'large-coffee', name: 'Cappuccino groß' };
        expectPage(1, applied).flush(pageResponse([secondProduct], 1, 21));
        await settle();

        expect(root.querySelector('article h3')?.textContent).toBe(secondProduct.name);
        expect(root.querySelector('.pagination')?.textContent).toContain('Seite 2 von 2');
    });

    // The editor receives the category and allergen catalogs and forwards its selection to the API.
    it('creates a product with the selected category and allergen', async () => {
        await load([]);
        root.querySelector<HTMLButtonElement>('.page-header button.primary')!.click();
        fixture.detectChanges();

        const editorNode = fixture.debugElement.query(By.directive(ProductEditor));
        const editor = editorNode.injector.get(ProductEditor);
        expect(editor.categories()).toEqual([category]);
        expect(editor.allergens()).toEqual([milk]);

        const request: ProductRequest = {
            name: coffee.name,
            description: coffee.description,
            price: coffee.price,
            lifecycleStatus: 'ACTIVE',
            extras: [],
            available: coffee.available,
            categoryId: category.id,
            allergenIds: [milk.id],
        };
        editor.saved.emit(request);

        const create = http.expectOne({ method: 'POST', url: '/api/products' });
        expect(create.request.body).toEqual(request);
        create.flush(coffee);

        // The refreshed page supplies the saved product and the updated result count.
        const refreshed = await vi.waitFor(() => expectPage(0));
        refreshed.flush(pageResponse([coffee]));
        await settle();

        expect(root.querySelector('app-product-editor')).toBeNull();
        expect(root.querySelector('article h3')?.textContent).toBe(coffee.name);
        expect(root.querySelector('.status-message')?.textContent).toContain('wurde gespeichert');
    });

    // Archiving the last matching item on a page sends the user back to the first result page.
    it('returns to the first page when archiving shrinks the filtered results', async () => {
        await load([coffee], 21);

        // Set status filter and apply it
        const status = root.querySelector<HTMLSelectElement>('.filters select')!;
        status.value = 'ACTIVE';
        status.dispatchEvent(new Event('input'));
        root.querySelector<HTMLButtonElement>('.filters button[type=submit]')!.click();

        const applied = '&lifecycleStatus=ACTIVE';
        expectPage(0, applied).flush(pageResponse([coffee], 0, 21));
        await settle();

        // Switch page.
        root.querySelector<HTMLButtonElement>('.pagination button:last-child')!.click();

        const lastProduct = { ...coffee, id: 'last-coffee', name: 'Letzter Cappuccino' };
        expectPage(1, applied).flush(pageResponse([lastProduct], 1, 21));
        await settle();

        // jsdom needs a stub for the native dialog methods.
        const dialog = root.querySelector('dialog')!;
        Object.defineProperties(dialog, {
            showModal: { value: () => dialog.setAttribute('open', ''), configurable: true },
            close: { value: () => dialog.removeAttribute('open'), configurable: true },
        });

        // Open delete dialog and confirm deletion.
        root.querySelector<HTMLButtonElement>('article button.danger')!.click();
        fixture.detectChanges();
        dialog.querySelector<HTMLButtonElement>('button.danger')!.click();

        http.expectOne({ method: 'DELETE', url: '/api/products/last-coffee' }).flush(null);

        // Product page should detect the missing page after the first page fetch call.
        const refreshed = await vi.waitFor(() => expectPage(1, applied));
        refreshed.flush(pageResponse([], 1, 20));
        expectPage(0, applied).flush(pageResponse([coffee], 0, 20));
        await settle();

        expect(root.querySelector('.pagination')).toBeNull();
        expect(root.querySelector('article h3')?.textContent).toBe(coffee.name);
        expect(root.querySelector('.status-message')?.textContent).toContain('wurde archiviert');
    });
});
