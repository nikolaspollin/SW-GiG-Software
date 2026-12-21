import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ServiceOrder } from './service-order-api';
import { TableOrders } from './table-orders';

const URL = '/api/service/tables/s1/orders';

function orderWith(status: 'PENDING' | 'SENT'): ServiceOrder {
    return {
        order: {
            id: 'order-1',
            tableName: 'Tisch 1',
            source: 'SERVICE',
            submittedAt: '2026-12-21T18:30:00Z',
            items: [],
            total: 0,
            currency: 'EUR',
        },
        receipt: { email: 'guest@example.com', status },
    };
}

describe('TableOrders', () => {
    beforeEach(() => vi.useFakeTimers());
    afterEach(() => vi.useRealTimers());

    it('checks a pending confirmation again until it was sent', () => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });
        const http = TestBed.inject(HttpTestingController);
        const fixture = TestBed.createComponent(TableOrders);
        fixture.componentRef.setInput('sessionId', 's1');
        fixture.detectChanges();

        http.expectOne(URL).flush([orderWith('PENDING')]);
        fixture.detectChanges();
        const element = fixture.nativeElement as HTMLElement;
        expect(element.textContent).toContain('wird gesendet');

        vi.advanceTimersByTime(2000);
        http.expectOne(URL).flush([orderWith('SENT')]);
        fixture.detectChanges();
        expect(element.textContent).toContain('guest@example.com gesendet');

        vi.advanceTimersByTime(10_000);
        http.verify();
    });
});
