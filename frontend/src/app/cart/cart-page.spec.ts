import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, provideRouter, Router } from '@angular/router';
import { BehaviorSubject } from 'rxjs';
import { Cart, CartApi, Product } from './cart-api';
import { CartPage } from './cart-page';

const emptyCart: Cart = { id: null, items: [], total: 0, currency: 'EUR', canSubmit: false };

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
            unitPrice: 12.5,
            total: 12.5,
            errors: [],
        },
    ],
    total: 12.5,
    currency: 'EUR',
    canSubmit: true,
};

const pasta: Product = {
    id: 'pasta',
    name: 'Pasta',
    price: 12.5,
    active: true,
    available: true,
    extras: {},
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

        expect((fixture.nativeElement as HTMLElement).textContent).toContain('Scan the QR code');
        http.expectNone((request) => request.url.startsWith('/api/'));
    });

    it('shows an empty cart and does not allow checking it', async () => {
        const fixture = await openCart('table-1', emptyCart);
        const element = fixture.nativeElement as HTMLElement;

        expect(element.textContent).toContain('Your cart is empty');
        expect(button(element, 'Check cart')?.disabled).toBe(true);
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
