import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Order } from './order-api';
import { OrdersPage } from './orders-page';

const serviceOrder: Order = {
    id: 'order-2',
    tableName: 'Tisch 1',
    source: 'SERVICE',
    submittedAt: '2026-12-21T18:30:00Z',
    items: [
        {
            id: 'item-1',
            productId: 'pasta',
            name: 'Pasta',
            quantity: 2,
            note: '',
            extras: [],
            unitPrice: 12.5,
            total: 25,
        },
    ],
    total: 25,
    currency: 'EUR',
};

describe('OrdersPage', () => {
    let http: HttpTestingController;

    beforeEach(() => {
        sessionStorage.clear();
        TestBed.configureTestingModule({
            providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
        });
        http = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        http.verify();
        sessionStorage.clear();
    });

    function open() {
        sessionStorage.setItem('gig.guest-access', 'table-1');
        const fixture = TestBed.createComponent(OrdersPage);
        fixture.detectChanges();
        const request = http.expectOne('/api/orders');
        expect(request.request.headers.get('Authorization')).toBe('Bearer table-1');
        return { fixture, request, element: fixture.nativeElement as HTMLElement };
    }

    it('does not call the API without access', () => {
        const fixture = TestBed.createComponent(OrdersPage);
        fixture.detectChanges();
        expect((fixture.nativeElement as HTMLElement).textContent).toContain('Scan the QR code');
    });

    it('lists orders and marks those taken by staff', () => {
        const { fixture, request, element } = open();
        request.flush([serviceOrder, { ...serviceOrder, id: 'order-1', source: 'QR' }]);
        fixture.detectChanges();

        const [service, guest] = [...element.querySelectorAll('article')];
        expect(service.textContent).toContain('2 × Pasta');
        expect(service.textContent).toContain('Taken by our staff');
        expect(service.querySelector('a')?.getAttribute('href')).toBe('/orders/order-2');
        expect(guest.textContent).not.toContain('Taken by our staff');
    });

    it('only says that nothing was ordered when the orders were loaded', () => {
        const { fixture, request, element } = open();
        request.flush(
            { detail: 'The dining session is closed.' },
            { status: 409, statusText: 'C' },
        );
        fixture.detectChanges();
        expect(element.querySelector('[role=alert]')?.textContent).toContain('session is closed');
        expect(element.textContent).not.toContain('Nothing has been ordered');

        fixture.componentInstance.reload();
        http.expectOne('/api/orders').flush([]);
        fixture.detectChanges();
        expect(element.textContent).toContain('Nothing has been ordered');
    });
});
