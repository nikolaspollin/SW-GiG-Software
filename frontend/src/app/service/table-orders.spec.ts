import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Amendment } from './amendment-api';
import { ServiceOrder } from './service-order-api';
import { TableOrders } from './table-orders';

const URL = '/api/service/tables/s1/orders';

const item = { productId: 'p', extras: [], unitPrice: 10, total: 10, quantity: 1, note: '' };
const order: ServiceOrder = {
    order: {
        id: 'order-1',
        tableName: 'Tisch 1',
        source: 'SERVICE',
        submittedAt: '2026-12-21T18:30:00Z',
        items: [
            { ...item, id: 'pasta', name: 'Pasta' },
            { ...item, id: 'soup', name: 'Suppe' },
        ],
        total: 20,
        currency: 'EUR',
    },
    receipt: null,
    amendments: [],
    clarifications: [],
};
const pending: Amendment = {
    id: 'amendment-1',
    version: 4,
    sessionId: 's1',
    tableName: 'Tisch 1',
    status: 'PENDING',
    reason: 'Allergie',
    author: 'Service',
    createdAt: '2026-12-21T18:40:00Z',
    changes: [{ itemId: 'soup', quantity: 1, note: 'Ohne Sahne' }],
    history: [
        {
            action: 'CREATED',
            author: 'Service',
            at: '2026-12-21T18:40:00Z',
            reason: 'Allergie',
            details: 'Suppe: 1 ×, Notiz: Ohne Sahne',
        },
    ],
};

describe('TableOrders', () => {
    let http: HttpTestingController;

    beforeEach(() => {
        vi.useFakeTimers();
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });
        http = TestBed.inject(HttpTestingController);
    });
    afterEach(() => {
        http.verify();
        vi.useRealTimers();
    });

    function open(loaded: ServiceOrder) {
        const fixture = TestBed.createComponent(TableOrders);
        fixture.componentRef.setInput('sessionId', 's1');
        fixture.detectChanges();
        const element = fixture.nativeElement as HTMLElement;

        const respond = (orders: ServiceOrder[]) => {
            http.expectOne(URL).flush(orders);
            fixture.detectChanges();
        };
        const click = (label: string) => {
            [...element.querySelectorAll('button')]
                .find((button) => button.textContent?.trim() === label)!
                .click();
            fixture.detectChanges();
        };
        const fill = (index: number, value: string) => {
            const field = element.querySelectorAll('input')[index];
            field.value = value;
            field.dispatchEvent(new Event('input'));
            fixture.detectChanges();
        };
        respond([loaded]);
        return { fixture, element, respond, click, fill };
    }

    it('checks a pending confirmation again until it was sent', () => {
        const email = 'guest@example.com';
        const page = open({ ...order, receipt: { email, status: 'PENDING' } });
        expect(page.element.textContent).toContain('wird gesendet');

        vi.advanceTimersByTime(2000);
        page.respond([{ ...order, receipt: { email, status: 'SENT' } }]);
        expect(page.element.textContent).toContain('guest@example.com gesendet');

        vi.advanceTimersByTime(10_000);
    });

    it('sends only the changed items and shows the corrected order', () => {
        const page = open(order);
        page.click('Bestellung korrigieren');
        const save = page.element.querySelector<HTMLButtonElement>('[type=submit]')!;
        page.fill(0, '0');
        expect(save.disabled).toBe(true);
        page.fill(4, 'Zu viel bestellt');
        expect(save.disabled).toBe(false);
        page.click('Korrektur speichern');

        const request = http.expectOne('/api/service/orders/order-1/amendments');
        expect(request.request.body).toEqual({
            reason: 'Zu viel bestellt',
            changes: [{ itemId: 'pasta', quantity: 0, note: '' }],
        });
        request.flush({ ...pending, status: 'APPLIED' });
        page.fixture.detectChanges();
        page.respond([{ ...order, order: { ...order.order, items: [order.order.items[1]] } }]);

        expect(page.element.textContent).toContain('Korrektur: Übernommen.');
        expect(page.element.textContent).not.toContain('Pasta');
        expect(page.element.querySelector('app-amendment-editor')).toBeNull();
    });

    it('explains invalid input once a field was left', () => {
        const page = open(order);
        page.click('Bestellung korrigieren');
        const editor = page.element.querySelector('app-amendment-editor')!;
        const [quantity, , , , reason] = editor.querySelectorAll('input');
        expect(editor.querySelector('.error')).toBeNull();

        for (const [index, field, value, valid, message] of [
            [0, quantity, '100', '2', 'ganze Zahl von 0 bis 99'],
            [4, reason, '   ', 'Allergie', 'Bitte gib einen Grund an.'],
        ] as const) {
            page.fill(index, value);
            field.dispatchEvent(new Event('blur'));
            page.fixture.detectChanges();
            expect(field.getAttribute('aria-invalid')).toBe('true');
            const error = editor.querySelector('#' + field.getAttribute('aria-describedby'));
            expect(error?.textContent).toContain(message);

            page.fill(index, valid);
            expect(field.getAttribute('aria-invalid')).toBe('false');
            expect(editor.querySelector('.error')).toBeNull();
        }
    });

    it('edits a pending amendment in its version and keeps the input after a conflict', () => {
        const page = open({ ...order, amendments: [pending] });
        expect(page.element.textContent).toContain('Wartet auf Freigabe');
        page.click('Korrektur bearbeiten');
        expect(page.element.querySelectorAll('input')[3].value).toBe('Ohne Sahne');
        page.fill(2, '2');
        page.click('Korrektur speichern');

        const request = http.expectOne('/api/service/amendments/amendment-1');
        expect(request.request.method).toBe('PUT');
        expect(request.request.body).toEqual({
            version: 4,
            reason: 'Allergie',
            changes: [{ itemId: 'soup', quantity: 2, note: 'Ohne Sahne' }],
        });
        request.flush({ detail: 'Inzwischen geändert.' }, { status: 409, statusText: 'Conflict' });
        page.fixture.detectChanges();

        expect(page.element.querySelector('[role=alert]')?.textContent).toBe(
            'Inzwischen geändert.',
        );
        expect(page.element.querySelectorAll('input')[2].value).toBe('2');
    });

    it('shows why the station rejected an amendment', () => {
        const rejected: Amendment = {
            ...pending,
            status: 'REJECTED',
            history: [
                ...pending.history,
                {
                    ...pending.history[0],
                    action: 'REJECTED',
                    author: 'Küche',
                    reason: 'Schon auf dem Teller',
                },
            ],
        };
        const { element } = open({ ...order, amendments: [rejected] });
        const summary = element.querySelector('app-amendment-summary')!.textContent;
        expect(summary).toContain('Abgelehnt');
        expect(summary).toContain('Grund: Allergie');
        expect(summary).toContain('Ablehnungsgrund: Schon auf dem Teller');
        expect(element.textContent).not.toContain('Korrektur bearbeiten');
    });

    it('cancels a pending amendment', () => {
        const page = open({ ...order, amendments: [pending] });
        page.click('Korrektur zurückziehen');
        const request = http.expectOne('/api/service/amendments/amendment-1');
        expect(request.request.method).toBe('DELETE');
        request.flush({ ...pending, status: 'CANCELLED' });
        page.fixture.detectChanges();
        page.respond([order]);
        expect(page.element.textContent).toContain('Korrektur: Zurückgezogen.');
    });
});
