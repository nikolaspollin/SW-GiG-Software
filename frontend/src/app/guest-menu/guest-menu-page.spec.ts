import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, provideRouter, Router } from '@angular/router';
import { BehaviorSubject } from 'rxjs';
import { GUEST_ACCESS_KEY } from '../shared/guest-access';
import type { Product } from '../shared/order-item-editor/order-item-models';
import type { GuestMenuResponse } from './api/guest-menu-models';
import { GuestMenuPage } from './guest-menu-page';

const CART_ITEMS_URL = '/api/order-drafts/current/items';
const CART_PRODUCT_URL = '/api/order-drafts/products/pasta';
const QR_HINT = 'Scanne den QR-Code an deinem Tisch, um zu bestellen.';
const TOKEN = 'guest-token';
const pasta: Product = {
    id: 'pasta',
    name: 'Pasta',
    price: 12.5,
    active: true,
    available: true,
    extras: { parmesan: { id: 'parmesan', name: 'Parmesan', surcharge: 1.5, maximumQuantity: 2 } },
    allergens: [{ id: 'wheat', name: 'Weizen' }],
};
const menu: GuestMenuResponse = {
    menu: { id: 'menu-1', name: 'Mittagskarte' },
    allergenOptions: [{ id: 'milk', name: 'Milch' }, ...pasta.allergens],
    categories: [
        {
            id: 'mains',
            name: 'Hauptgerichte',
            products: [
                {
                    id: pasta.id,
                    name: pasta.name,
                    description: 'Mit Tomatensauce',
                    price: 12,
                    available: true,
                    allergens: pasta.allergens,
                },
                {
                    id: 'pizza',
                    name: 'Pizza',
                    description: null,
                    price: 10,
                    available: false,
                    allergens: [],
                },
            ],
        },
    ],
    page: { number: 0, size: 4, totalElements: 1, totalPages: 1 },
};

describe('GuestMenuPage', () => {
    let fixture: ComponentFixture<GuestMenuPage>;
    let http: HttpTestingController;
    let root: HTMLElement;
    let fragments: BehaviorSubject<string | null>;

    beforeEach(() => {
        sessionStorage.setItem(GUEST_ACCESS_KEY, TOKEN);
        fragments = new BehaviorSubject<string | null>(null);
        TestBed.configureTestingModule({
            providers: [
                provideRouter([]),
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: ActivatedRoute, useValue: { fragment: fragments } },
            ],
        });
        vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
        fixture = TestBed.createComponent(GuestMenuPage);
        http = TestBed.inject(HttpTestingController);
        root = fixture.nativeElement;
    });

    afterEach(() => {
        sessionStorage.removeItem(GUEST_ACCESS_KEY);
        http.verify();
    });

    async function refreshView() {
        await fixture.whenStable();
        fixture.detectChanges();
    }

    async function loadMenu(response = menu) {
        fixture.detectChanges();
        http.expectOne({ method: 'GET', url: '/api/guest/menu?page=0' }).flush(response);
        await refreshView();
    }

    function addPastaButton() {
        return root.querySelector<HTMLButtonElement>('button[aria-label="Pasta hinzufügen"]')!;
    }

    async function openEditor(token = TOKEN) {
        addPastaButton().click();

        const request = http.expectOne({ method: 'GET', url: CART_PRODUCT_URL });
        expect(request.request.headers.get('Authorization')).toBe(`Bearer ${token}`);
        request.flush(pasta);
        await refreshView();

        return root.querySelector<HTMLElement>('app-order-item-editor')!;
    }

    function setValue(field: HTMLInputElement | HTMLTextAreaElement, value: string) {
        field.value = value;
        field.dispatchEvent(new Event('input'));
        fixture.detectChanges();
    }

    // Load the current product details and save the selection through the existing cart API.
    it('adds an available menu product to the guest cart', async () => {
        await loadMenu();
        expect(root.querySelector('button[aria-label="Pizza hinzufügen"]')).toBeNull();
        expect(root.querySelector('a[href="/cart"]')?.textContent).toContain('Zum Warenkorb');
        const description = root.querySelector('.product-description')!;
        expect(description.firstElementChild?.textContent).toContain('Weizen');
        expect(description.lastElementChild?.textContent).toContain('Mit Tomatensauce');

        const editor = await openEditor();
        expect(editor.querySelector('h2')?.textContent).toContain('Pasta');
        setValue(editor.querySelector<HTMLInputElement>('#item-quantity')!, '2');
        setValue(editor.querySelector<HTMLInputElement>('#extra-parmesan')!, '1');
        setValue(editor.querySelector<HTMLTextAreaElement>('#item-note')!, 'Ohne Salz');
        editor.querySelector<HTMLButtonElement>('button[type=submit]')!.click();

        // The API receives the selections from the editor, including the extra from the lookup.
        const request = http.expectOne({ method: 'POST', url: CART_ITEMS_URL });
        expect(request.request.headers.get('Authorization')).toBe(`Bearer ${TOKEN}`);
        expect(request.request.body).toEqual({
            productId: 'pasta',
            quantity: 2,
            note: 'Ohne Salz',
            extras: [{ extraId: 'parmesan', quantity: 1 }],
        });
        request.flush({ id: 'cart-1' });
        await refreshView();

        expect(root.querySelector('app-order-item-editor')).toBeNull();
        expect(root.textContent).toContain('Pasta wurde zum Warenkorb hinzugefügt.');
    });

    // The public menu stays usable without a table session.
    it('shows the QR hint and disables adding products without table access', async () => {
        sessionStorage.removeItem(GUEST_ACCESS_KEY);
        await loadMenu();

        expect(root.querySelector('h1')?.textContent).toContain('Mittagskarte');
        expect(root.querySelector('.qr-hint')?.textContent).toContain(QR_HINT);
        expect(addPastaButton().disabled).toBe(true);
        http.expectNone(CART_PRODUCT_URL);
    });

    // Apply exclusions from the first page and carry them forward while browsing the menu.
    it('sends excluded allergens when applying filters and paging', async () => {
        sessionStorage.removeItem(GUEST_ACCESS_KEY);
        const page = { ...menu.page, totalElements: 5, totalPages: 2 };
        const category = { ...menu.categories[0], products: [menu.categories[0].products[0]] };
        const firstPage = { ...menu, page, categories: [category] };
        const nextPage = {
            ...menu,
            page: { ...page, number: 1 },
            categories: [{ id: 'drinks', name: 'Getränke', products: [] }],
        };
        await loadMenu(firstPage);

        // Start on the second page with the full selection.
        const next = root.querySelector<HTMLButtonElement>('.pagination button:last-child')!;
        next.click();
        http.expectOne('/api/guest/menu?page=1&expectedMenuId=menu-1').flush(nextPage);
        await refreshView();

        const filter = root.querySelector<HTMLDetailsElement>('.allergen-filter')!;
        filter.open = true;
        const [milk, wheat] = filter.querySelectorAll<HTMLInputElement>('input[type=checkbox]');
        expect(milk.checked).toBe(true);
        expect(wheat.checked).toBe(true);

        // Unchecking wheat prepares the filter. Applying it sends only the excluded ID.
        wheat.click();
        http.expectNone((request) => request.url === '/api/guest/menu');
        filter.querySelector('button')!.click();
        http.expectOne(
            '/api/guest/menu?page=0&expectedMenuId=menu-1&excludedAllergenIds=wheat',
        ).flush({
            ...firstPage,
            categories: [{ ...category, products: [] }],
        });
        await refreshView();

        expect(root.querySelector('.product-list h2')?.textContent).toBe('Hauptgerichte');
        expect(root.textContent).toContain('Keine passenden Produkte in dieser Kategorie.');
        expect(wheat.checked).toBe(false);

        // Pagination still uses the applied exclusions.
        next.click();
        http.expectOne(
            '/api/guest/menu?page=1&expectedMenuId=menu-1&excludedAllergenIds=wheat',
        ).flush(nextPage);
        await refreshView();
    });

    // The stored token still authorizes cart requests after the router removes it from the URL.
    it('uses the scanned table token after clearing the fragment', async () => {
        const scannedToken = 'scanned-table';
        sessionStorage.removeItem(GUEST_ACCESS_KEY);
        fragments.next(`access=${scannedToken}`);
        await loadMenu();

        expect(sessionStorage.getItem(GUEST_ACCESS_KEY)).toBe(scannedToken);
        expect(TestBed.inject(Router).navigate).toHaveBeenCalledWith([], {
            relativeTo: TestBed.inject(ActivatedRoute),
            fragment: undefined,
            queryParamsHandling: 'preserve',
            replaceUrl: true,
        });

        fragments.next(null);
        await refreshView();

        expect(root.textContent).not.toContain(QR_HINT);
        expect(await openEditor(scannedToken)).not.toBeNull();
    });
});
