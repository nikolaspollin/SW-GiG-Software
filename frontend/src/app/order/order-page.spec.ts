import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { newSubmissionKey, Order } from './order-api';
import { OrderPage } from './order-page';

const order: Order = {
    id: 'order-1',
    tableName: 'Tisch 1',
    source: 'QR',
    submittedAt: '2026-12-13T18:30:00Z',
    items: [
        {
            id: 'item-1',
            productId: 'pasta',
            name: 'Pasta',
            quantity: 2,
            note: 'No garlic',
            extras: [{ extraId: 'cheese', name: 'Parmesan', quantity: 1, surcharge: 1.5 }],
            unitPrice: 14,
            total: 28,
        },
        {
            id: 'item-2',
            productId: 'water',
            name: 'Mineralwasser',
            quantity: 1,
            note: '',
            extras: [],
            unitPrice: 3.2,
            total: 3.2,
        },
    ],
    total: 31.2,
    currency: 'EUR',
};

describe('OrderPage', () => {
    let http: HttpTestingController;

    beforeEach(() => {
        sessionStorage.clear();
        TestBed.configureTestingModule({
            imports: [OrderPage],
            providers: [
                provideRouter([]),
                provideHttpClient(),
                provideHttpClientTesting(),
                {
                    provide: ActivatedRoute,
                    useValue: { paramMap: of(convertToParamMap({ orderId: 'order-1' })) },
                },
            ],
        });
        http = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        http.verify();
        sessionStorage.clear();
    });

    async function openOrder() {
        sessionStorage.setItem('gig.guest-access', 'table-1');
        const fixture = TestBed.createComponent(OrderPage);
        fixture.detectChanges();
        const request = http.expectOne('/api/orders/order-1');
        expect(request.request.headers.get('Authorization')).toBe('Bearer table-1');
        return { fixture, request };
    }

    it('asks for the table QR code and does not call the API without access', async () => {
        const fixture = TestBed.createComponent(OrderPage);
        await fixture.whenStable();

        expect((fixture.nativeElement as HTMLElement).textContent).toContain('Scan the QR code');
        http.expectNone((request) => request.url.startsWith('/api/'));
    });

    it('shows the confirmed items with their prices and focuses the heading', async () => {
        const { fixture, request } = await openOrder();
        request.flush(order);
        await fixture.whenStable();

        const element = fixture.nativeElement as HTMLElement;
        expect(element.textContent).toContain('Order received');
        expect(element.textContent).toContain('Tisch 1');
        expect(element.textContent).toContain('2 × Pasta');
        expect(element.textContent).toContain('1 × Parmesan per serving');
        expect(element.textContent).toContain('Note: No garlic');
        expect(element.textContent).toContain('Total: €31.20');
        expect(element.textContent).not.toContain('Note: \n');
        expect(document.activeElement).toBe(element.querySelector('h1'));
    });

    it("shows the server's message when the order cannot be loaded", async () => {
        const { fixture, request } = await openOrder();
        request.flush({ detail: 'Order not found.' }, { status: 404, statusText: 'Not Found' });
        await fixture.whenStable();

        const element = fixture.nativeElement as HTMLElement;
        expect(element.querySelector('[role=alert]')?.textContent).toContain('Order not found.');
        expect(element.textContent).not.toContain('Order received');
    });
});

describe('newSubmissionKey', () => {
    it('creates distinct version 4 UUIDs', () => {
        const keys = new Set(Array.from({ length: 20 }, () => newSubmissionKey()));

        expect(keys.size).toBe(20);
        for (const key of keys) {
            expect(key).toMatch(
                /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/,
            );
        }
    });
});
