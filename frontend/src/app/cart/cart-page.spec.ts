import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, provideRouter, Router } from '@angular/router';
import { BehaviorSubject } from 'rxjs';
import { Order } from '../order/order-api';
import type { Product } from '../shared/order-item-editor/order-item-models';
import { Cart, CartApi } from './cart-api';
import { CartPage } from './cart-page';

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;
const conflict = { status: 409, statusText: 'Conflict' };

const emptyCart: Cart = {
    id: null,
    items: [],
    total: 0,
    currency: 'EUR',
    canSubmit: false,
    version: 'v0',
};

const cartWithPasta: Cart = {
    id: 'cart-1',
    items: [
        {
            id: 'item-1',
            productId: 'pasta',
            name: 'Pasta',
            quantity: 1,
            note: '',
            extras: [],
            allergens: [{ id: 'wheat', name: 'Wheat' }],
            unitPrice: 12.5,
            total: 12.5,
            errors: [],
        },
    ],
    total: 12.5,
    currency: 'EUR',
    canSubmit: true,
    version: 'v1',
};

const cartWithWater: Cart = {
    ...cartWithPasta,
    items: [
        {
            ...cartWithPasta.items[0],
            id: 'item-2',
            productId: 'water',
            name: 'Mineralwasser',
            allergens: [],
            unitPrice: 3.2,
            total: 3.2,
        },
    ],
    total: 3.2,
    version: 'v2',
};

const order: Order = {
    id: 'order-1',
    tableName: 'Tisch 1',
    source: 'QR',
    submittedAt: '2026-12-13T18:30:00Z',
    items: [{ ...cartWithPasta.items[0], extras: [], unitPrice: 12.5, total: 12.5 }],
    total: 12.5,
    currency: 'EUR',
};

const pasta: Product = {
    id: 'pasta',
    name: 'Pasta',
    price: 12.5,
    active: true,
    available: true,
    extras: {},
    allergens: [],
};

describe('CartPage', () => {
    let http: HttpTestingController;
    let fragments: BehaviorSubject<string | null>;

    beforeEach(() => {
        sessionStorage.clear();
        fragments = new BehaviorSubject<string | null>(null);
        TestBed.configureTestingModule({
            imports: [CartPage],
            providers: [
                provideRouter([]),
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: ActivatedRoute, useValue: { fragment: fragments } },
            ],
        });
        http = TestBed.inject(HttpTestingController);
        vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    });

    afterEach(() => {
        http.verify();
        sessionStorage.clear();
    });

    async function openCart(token: string, cart: Cart) {
        sessionStorage.setItem('gig.guest-access', token);
        const fixture = TestBed.createComponent(CartPage);
        fixture.detectChanges();
        http.expectOne('/api/order-drafts/current').flush(cart);
        await vi.waitFor(() => expect(fixture.componentInstance.busy()).toBe(false));
        fixture.detectChanges();
        return fixture;
    }

    function button(element: HTMLElement, label: string) {
        return [...element.querySelectorAll('button')].find(
            (candidate) => candidate.textContent?.trim() === label,
        );
    }

    it('asks for the table QR code and does not call the API without access', async () => {
        const fixture = TestBed.createComponent(CartPage);
        await fixture.whenStable();

        const element = fixture.nativeElement as HTMLElement;
        expect(element.textContent).toContain('Scan the QR code');
        expect(element.querySelector('a[href="/menu"]')?.textContent?.trim()).toBe('Back to menu');
        http.expectNone((request) => request.url.startsWith('/api/'));
    });

    it('shows an empty cart and does not allow checking or ordering it', async () => {
        const fixture = await openCart('table-1', emptyCart);
        const element = fixture.nativeElement as HTMLElement;

        expect(element.textContent).toContain('Your cart is empty');
        expect(button(element, 'Check cart')?.disabled).toBe(true);
        expect(button(element, 'Place order')?.disabled).toBe(true);
    });

    it('shows the allergens for each cart item', async () => {
        // The cart response already carries the allergens for each product.
        const fixture = await openCart('table-1', {
            ...cartWithPasta,
            items: [...cartWithPasta.items, ...cartWithWater.items],
        });
        const element = fixture.nativeElement as HTMLElement;
        const [pastaItem, waterItem] = element.querySelectorAll('article');

        expect(pastaItem.querySelector('[aria-label="Allergens"] li')?.textContent).toBe('Wheat');
        expect(waterItem.querySelector('[aria-label="Allergens"]')).toBeNull();
    });

    it('edits an item with the current product options', async () => {
        const fixture = await openCart('table-1', cartWithPasta);
        const page = fixture.componentInstance;

        button(fixture.nativeElement, 'Edit')?.click();
        http.expectOne('/api/order-drafts/products/pasta').flush(pasta);
        await vi.waitFor(() => expect(page.editor()?.product).toEqual(pasta));

        void page.save({ productId: 'pasta', quantity: 2, note: '', extras: [] });
        const update = http.expectOne('/api/order-drafts/current/items/item-1');
        expect(update.request.method).toBe('PUT');
        update.flush({ ...cartWithPasta, total: 25 });

        await vi.waitFor(() => expect(page.cart()?.total).toBe(25));
        expect(page.editor()).toBeNull();
        expect(page.message()).toContain('Cart saved');
    });

    it('places the order and opens its confirmation', async () => {
        const fixture = await openCart('table-1', cartWithPasta);
        const router = TestBed.inject(Router);

        button(fixture.nativeElement, 'Place order')?.click();
        const submit = http.expectOne('/api/orders');
        expect(submit.request.method).toBe('POST');
        expect(submit.request.headers.get('Authorization')).toBe('Bearer table-1');
        expect(submit.request.body.submissionKey).toMatch(UUID);
        expect(submit.request.body.cartVersion).toBe('v1');
        submit.flush(order);

        await vi.waitFor(() =>
            expect(router.navigate).toHaveBeenCalledWith(['/orders', 'order-1']),
        );
    });

    it('retries a lost order with the same key, but not for a cart that changed since', async () => {
        const fixture = await openCart('table-1', cartWithPasta);
        const page = fixture.componentInstance;

        void page.placeOrder();
        const lost = http.expectOne('/api/orders');
        const key = lost.request.body.submissionKey;
        lost.error(new ProgressEvent('error'));
        await vi.waitFor(() => expect(page.busy()).toBe(false));
        expect(page.error()).toContain('Could not reach the restaurant');
        expect(page.cart()).toEqual(cartWithPasta);

        void page.placeOrder();
        const retry = http.expectOne('/api/orders');
        expect(retry.request.body).toEqual({ submissionKey: key, cartVersion: 'v1' });
        retry.error(new ProgressEvent('error'));
        await vi.waitFor(() => expect(page.busy()).toBe(false));

        // The pasta was ordered after all. After refreshing, the table orders water.
        void page.reload();
        http.expectOne('/api/order-drafts/current').flush(cartWithWater);
        await vi.waitFor(() => expect(page.busy()).toBe(false));

        void page.placeOrder();
        const water = http.expectOne('/api/orders');
        expect(water.request.body.submissionKey).not.toBe(key);
        expect(water.request.body.cartVersion).toBe('v2');
        water.flush(order);
        await vi.waitFor(() => expect(page.busy()).toBe(false));
    });

    it('shows a cart that changed in the meantime instead of ordering it unseen', async () => {
        const fixture = await openCart('table-1', cartWithPasta);
        const page = fixture.componentInstance;
        const changed: Cart = {
            ...cartWithPasta,
            items: [{ ...cartWithPasta.items[0], quantity: 3, total: 37.5 }],
            total: 37.5,
            version: 'v3',
        };

        void page.placeOrder();
        const first = http.expectOne('/api/orders');
        first.flush(
            { detail: 'Your cart changed since you last saw it.', cart: changed },
            conflict,
        );
        await vi.waitFor(() => expect(page.busy()).toBe(false));
        fixture.detectChanges();

        const element = fixture.nativeElement as HTMLElement;
        expect(element.querySelector('[role=alert]')?.textContent).toContain('Your cart changed');
        expect(element.textContent).toContain('3 × Pasta');
        expect(page.cart()).toEqual(changed);
        expect(TestBed.inject(Router).navigate).not.toHaveBeenCalled();

        // Placing the order again confirms the cart the guest now sees.
        void page.placeOrder();
        const confirmed = http.expectOne('/api/orders');
        expect(confirmed.request.body.cartVersion).toBe('v3');
        expect(confirmed.request.body.submissionKey).not.toBe(first.request.body.submissionKey);
        confirmed.flush(order);
        await vi.waitFor(() =>
            expect(TestBed.inject(Router).navigate).toHaveBeenCalledWith(['/orders', 'order-1']),
        );
    });

    it('keeps the cart and shows which items cannot be prepared', async () => {
        const fixture = await openCart('table-1', cartWithPasta);
        const page = fixture.componentInstance;

        void page.placeOrder();
        http.expectOne('/api/orders').flush(
            { detail: "Pasta can't be prepared right now." },
            { status: 422, statusText: 'Unprocessable Entity' },
        );
        // The cart is reloaded so the guest sees its current state.
        await vi.waitFor(() => http.expectOne('/api/order-drafts/current').flush(cartWithPasta));
        await vi.waitFor(() => expect(page.busy()).toBe(false));
        fixture.detectChanges();

        const alert = (fixture.nativeElement as HTMLElement).querySelector('[role=alert]');
        expect(alert?.textContent).toContain("Pasta can't be prepared right now.");
        expect(page.cart()).toEqual(cartWithPasta);
        expect(TestBed.inject(Router).navigate).not.toHaveBeenCalled();
    });

    it('shows the error and hides the cart when access is rejected', async () => {
        sessionStorage.setItem('gig.guest-access', 'revoked');
        const fixture = TestBed.createComponent(CartPage);
        fixture.detectChanges();

        http.expectOne('/api/order-drafts/current').flush(
            { detail: 'Invalid guest access.' },
            { status: 401, statusText: 'Unauthorized' },
        );
        await vi.waitFor(() => expect(fixture.componentInstance.busy()).toBe(false));
        fixture.detectChanges();

        const alert = (fixture.nativeElement as HTMLElement).querySelector('[role=alert]');
        expect(alert?.textContent).toContain('Invalid guest access.');
        expect(fixture.componentInstance.cart()).toBeNull();
    });

    it('ignores a late response for the previous table after switching tables', async () => {
        sessionStorage.setItem('gig.guest-access', 'table-1');
        const fixture = TestBed.createComponent(CartPage);
        fixture.detectChanges();
        const oldRequest = http.expectOne('/api/order-drafts/current');

        fragments.next('access=table-2');
        const newRequest = http.expectOne('/api/order-drafts/current');
        expect(newRequest.request.headers.get('Authorization')).toBe('Bearer table-2');
        newRequest.flush({ ...emptyCart, id: 'new-cart' });
        await vi.waitFor(() => expect(fixture.componentInstance.cart()?.id).toBe('new-cart'));

        oldRequest.flush({ ...emptyCart, id: 'old-cart' });
        await Promise.resolve();

        expect(fixture.componentInstance.cart()?.id).toBe('new-cart');
        expect(sessionStorage.getItem('gig.guest-access')).toBe('table-2');
    });
});

describe('CartApi', () => {
    let api: CartApi;
    let http: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });
        api = TestBed.inject(CartApi);
        http = TestBed.inject(HttpTestingController);
    });

    afterEach(() => http.verify());

    it('sends the guest token as bearer token instead of a session id', () => {
        api.getCart('guest-token').subscribe();

        const request = http.expectOne('/api/order-drafts/current');
        expect(request.request.headers.get('Authorization')).toBe('Bearer guest-token');
        expect(request.request.params.has('sessionId')).toBe(false);
        request.flush(emptyCart);
    });

    it('adds and updates items without sending prices', () => {
        const item = { productId: 'pasta', quantity: 2, note: 'No salt', extras: [] };

        api.addItem('token', item).subscribe();
        const add = http.expectOne('/api/order-drafts/current/items');
        expect(add.request.method).toBe('POST');
        expect(add.request.body).toEqual(item);
        add.flush(emptyCart);

        api.updateItem('token', 'item-1', item).subscribe();
        const update = http.expectOne('/api/order-drafts/current/items/item-1');
        expect(update.request.method).toBe('PUT');
        expect(update.request.body).toEqual(item);
        update.flush(emptyCart);
    });
});
