import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { GuestOrder, GuestQuestion, newSubmissionKey } from './order-api';
import { OrderPage } from './order-page';

const order: GuestOrder = {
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
    status: 'IN_PROGRESS',
    amendments: [],
    clarifications: [],
};
const question: GuestQuestion = {
    id: 'q1',
    version: 1,
    productName: 'Pasta',
    note: 'No garlic',
    question: 'None at all?',
    status: 'SENT',
    reply: null,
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

    it('lists corrections and the current status', async () => {
        const { fixture, request } = await openOrder();
        const change = { itemId: 'item-1', productName: 'Pasta', previousQuantity: 2 };
        request.flush({
            ...order,
            status: 'DELIVERED',
            amendments: [
                {
                    id: 'a1',
                    status: 'APPLIED',
                    updatedAt: '2026-12-13T18:40:00Z',
                    changes: [{ ...change, previousNote: '', quantity: 3, note: 'No garlic' }],
                },
                {
                    id: 'a2',
                    status: 'REJECTED',
                    updatedAt: '2026-12-13T18:45:00Z',
                    changes: [{ ...change, previousNote: '', quantity: 0, note: '' }],
                },
            ],
        });
        await fixture.whenStable();

        const text = (fixture.nativeElement as HTMLElement).textContent;
        expect(text).toContain('Delivered');
        expect(text).not.toContain('Order received');
        expect(text).toContain('Pasta: 2 × → 3 ×, note: No garlic');
        expect(text).toContain('Not possible');
        expect(text).toContain('Pasta: 2 × removed');
    });

    async function openQuestion() {
        const { fixture, request } = await openOrder();
        request.flush({ ...order, clarifications: [question] });
        await fixture.whenStable();
        const element = fixture.nativeElement as HTMLElement;
        const button = (label: string) =>
            [...element.querySelectorAll('button')].find(
                (candidate) => candidate.textContent?.trim() === label,
            );
        const click = async (label: string) => {
            button(label)!.click();
            await fixture.whenStable();
        };
        const type = async (text: string) => {
            const field = element.querySelector('textarea')!;
            field.value = text;
            field.dispatchEvent(new Event('input'));
            await fixture.whenStable();
        };
        const flush = async (method: string, url: string, body: object) => {
            const sent = http.expectOne({ method, url });
            sent.flush(body);
            await fixture.whenStable();
            return sent.request;
        };
        return { fixture, element, button, click, type, flush };
    }

    it('sends a reply and edits it until staff confirm it', async () => {
        const page = await openQuestion();
        expect(page.button('Send reply')!.disabled).toBe(true);
        await page.type('A little');
        await page.click('Send reply');
        const answered = { ...question, version: 2, status: 'ANSWERED', reply: 'A little' };
        const url = '/api/orders/clarifications/q1/reply';
        const first = await page.flush('PUT', url, answered);
        expect(first.body).toEqual({ version: 1, reply: 'A little' });
        expect(first.headers.get('Authorization')).toBe('Bearer table-1');
        expect(page.element.textContent).toContain('Reply sent.');
        expect(page.element.textContent).toContain('Your reply: A little');

        await page.click('Edit reply');
        await page.type('None');
        await page.click('Discard changes');
        expect(page.element.textContent).toContain('Your reply: A little');
        await page.click('Edit reply');
        expect(page.element.querySelector('textarea')!.value).toBe('A little');
        await page.type('None');
        await page.click('Send reply');
        http.expectOne(url).flush(
            { detail: 'Already confirmed.' },
            { status: 409, statusText: 'C' },
        );
        await page.fixture.whenStable();
        expect(page.element.querySelector('[role=alert]')?.textContent).toBe('Already confirmed.');

        await page.click('Refresh order');
        await page.flush('GET', '/api/orders/order-1', {
            ...order,
            clarifications: [{ ...answered, version: 3, status: 'CONFIRMED' }],
        });
        expect(page.element.textContent).toContain('Confirmed by our staff');
        expect(page.element.querySelector('textarea')).toBeNull();
        expect(page.button('Edit reply')).toBeUndefined();
    });

    it('keeps an unsent reply when the order is refreshed and removes it on request', async () => {
        const page = await openQuestion();
        await page.type('A little');
        await page.click('Refresh order');
        await page.flush('GET', '/api/orders/order-1', { ...order, clarifications: [question] });
        expect(page.element.querySelector('textarea')!.value).toBe('A little');

        await page.click('Discard reply');
        expect(page.element.querySelector('textarea')!.value).toBe('');
        expect(page.button('Discard reply')).toBeUndefined();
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
