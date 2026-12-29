import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import type { Product } from '../shared/order-item-editor/order-item-models';
import type { TableDraft } from './service-draft-api';
import { ServiceOrder } from './service-order-api';
import { TableDraftPage } from './table-draft-page';

const DRAFT_URL = '/api/service/tables/s1/draft';
const ORDERS_URL = '/api/service/tables/s1/orders';
const EMAIL = 'guest@example.com';

const pasta: Product = {
    id: 'pasta',
    name: 'Pasta',
    price: 12.5,
    active: true,
    available: true,
    allergens: [{ id: 'wheat', name: 'Weizen' }],
    extras: {},
};

const emptyDraft: TableDraft = {
    sessionId: 's1',
    tableName: 'Tisch 1',
    draft: { id: null, items: [], total: 0, currency: 'EUR', canSubmit: false, version: 'v0' },
};

const pastaDraft: TableDraft = {
    ...emptyDraft,
    draft: {
        id: 'draft',
        items: [
            {
                id: 'item-1',
                productId: 'pasta',
                name: 'Pasta',
                quantity: 2,
                note: 'Ohne Salz',
                extras: [],
                allergens: pasta.allergens,
                unitPrice: 12.5,
                total: 25,
                errors: [],
            },
        ],
        total: 25,
        currency: 'EUR',
        canSubmit: true,
        version: 'v1',
    },
};

const placedOrder: ServiceOrder = {
    order: {
        id: 'order-1',
        tableName: 'Tisch 1',
        source: 'SERVICE',
        submittedAt: '2026-12-21T18:30:00Z',
        items: [{ ...pastaDraft.draft.items[0], extras: [], unitPrice: 12.5, total: 25 }],
        total: 25,
        currency: 'EUR',
    },
    receipt: null,
    amendments: [],
    clarifications: [],
};

describe('TableDraftPage', () => {
    let http: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [
                provideRouter([]),
                provideHttpClient(),
                provideHttpClientTesting(),
                {
                    provide: ActivatedRoute,
                    useValue: { snapshot: { paramMap: convertToParamMap({ sessionId: 's1' }) } },
                },
            ],
        });
        http = TestBed.inject(HttpTestingController);
    });

    afterEach(() => http.verify());

    function open(table: TableDraft) {
        const fixture = TestBed.createComponent(TableDraftPage);
        fixture.detectChanges();
        http.expectOne(DRAFT_URL).flush(table);
        http.expectOne((request) => request.url === '/api/service/products').flush({
            content: [pasta],
            page: { number: 0, size: 10, totalElements: 1, totalPages: 1 },
        });
        fixture.detectChanges();
        http.expectOne(ORDERS_URL).flush([]);
        fixture.detectChanges();
        const element = fixture.nativeElement as HTMLElement;
        const click = (label: string) => {
            element.querySelector<HTMLButtonElement>(`button[aria-label="${label}"]`)!.click();
            fixture.detectChanges();
        };
        return { fixture, element, click, page: fixture.componentInstance };
    }

    it('adds a product to the draft without sending prices', () => {
        const { fixture, element, click, page } = open(emptyDraft);
        expect(element.textContent).toContain('Noch keine Positionen');
        expect(element.querySelector('.products app-allergen-pills')?.textContent).toContain(
            'Weizen',
        );

        click('Pasta hinzufügen');
        expect(element.querySelector('app-order-item-editor h2')?.textContent).toContain(
            'Pasta hinzufügen',
        );
        const item = { productId: 'pasta', quantity: 2, note: 'Ohne Salz', extras: [] };
        page.save(item);
        const request = http.expectOne(`${DRAFT_URL}/items`);
        expect(request.request.method).toBe('POST');
        expect(request.request.body).toEqual(item);
        request.flush(pastaDraft);
        fixture.detectChanges();

        expect(page.editor()).toBeNull();
        expect(element.textContent).toContain('2 × Pasta');

        // Check the draft item separately from the product search result.
        const draftItem = element.querySelector('[aria-labelledby="draft-title"] article');
        expect(draftItem?.querySelector('app-allergen-pills li')?.textContent).toBe('Weizen');

        expect(element.querySelector('.total')?.textContent).toContain('25,00');
        expect(element.querySelector('[role=status]')?.textContent).toContain(
            'noch nichts bestellt',
        );
    });

    it('edits and removes an item', () => {
        const { click, page } = open(pastaDraft);

        click('Pasta bearbeiten');
        http.expectOne('/api/service/products/pasta').flush(pasta);
        page.save({ productId: 'pasta', quantity: 3, note: '', extras: [] });
        const update = http.expectOne(`${DRAFT_URL}/items/item-1`);
        expect(update.request.method).toBe('PUT');
        update.flush(pastaDraft);

        page.remove(pastaDraft.draft.items[0]);
        const removal = http.expectOne(`${DRAFT_URL}/items/item-1`);
        expect(removal.request.method).toBe('DELETE');
        removal.flush(emptyDraft);
        expect(page.table()).toEqual(emptyDraft);
    });

    it('keeps the editor open when saving fails', () => {
        const { fixture, element, click, page } = open(emptyDraft);

        click('Pasta hinzufügen');
        page.save({ productId: 'pasta', quantity: 1, note: '', extras: [] });
        http.expectOne(`${DRAFT_URL}/items`).flush(
            {},
            { status: 422, statusText: 'Unprocessable Entity' },
        );
        fixture.detectChanges();

        expect(page.editor()).not.toBeNull();
        expect(element.querySelector('[role=alert]')?.textContent).toContain('nicht bestellbar');
    });

    it('marks items that can no longer be ordered and shows no total', () => {
        const [item] = pastaDraft.draft.items;
        const { element } = open({
            ...pastaDraft,
            draft: {
                ...pastaDraft.draft,
                items: [{ ...item, unitPrice: null, total: null, errors: ['Not available.'] }],
                total: null,
                canSubmit: false,
            },
        });

        expect(element.textContent).toContain('So nicht mehr bestellbar');
        expect(element.querySelector('.total')?.textContent).toContain('Positionen prüfen');
        expect(submitButton(element).disabled).toBe(true);
    });

    const submitButton = (element: HTMLElement) =>
        element.querySelector<HTMLButtonElement>('app-submit-order button')!;

    it('needs an address for a confirmation and submits the shown draft', () => {
        const { fixture, element } = open(pastaDraft);
        element.querySelector<HTMLInputElement>('app-submit-order [type=checkbox]')!.click();
        fixture.detectChanges();
        expect(submitButton(element).disabled).toBe(true);

        const email = element.querySelector<HTMLInputElement>('[type=email]')!;
        for (const [value, disabled] of [
            ['guest', true],
            [EMAIL, false],
        ] as const) {
            email.value = value;
            email.dispatchEvent(new Event('input'));
            fixture.detectChanges();
            expect(submitButton(element).disabled).toBe(disabled);
        }
        submitButton(element).click();

        const submit = http.expectOne(ORDERS_URL);
        expect(submit.request.method).toBe('POST');
        expect(submit.request.body).toEqual({
            submissionKey: expect.any(String),
            cartVersion: 'v1',
            receiptEmail: EMAIL,
        });
        submit.flush({ ...placedOrder, receipt: { email: EMAIL, status: 'PENDING' } });
        // Guests already added something new. The address must not be kept for that order.
        http.expectOne(DRAFT_URL).flush(pastaDraft);
        fixture.detectChanges();
        http.expectOne(ORDERS_URL).flush([
            { ...placedOrder, receipt: { email: EMAIL, status: 'FAILED' } },
        ]);
        fixture.detectChanges();

        expect(element.querySelector('[role=status]')?.textContent).toContain(EMAIL);
        expect(element.querySelector('[type=email]')).toBeNull();
        const orders = element.querySelector('app-table-orders')!;
        expect(orders.textContent).toContain('2 × Pasta');
        expect(orders.textContent).toContain('konnte nicht gesendet werden');
    });

    it('retries a lost submission with the same key', () => {
        const { page } = open(pastaDraft);
        page.submitOrder(null);
        const lost = http.expectOne(ORDERS_URL);
        lost.error(new ProgressEvent('error'));
        expect(page.error()).toContain('nicht erreichbar');

        page.submitOrder(null);
        const retry = http.expectOne(ORDERS_URL);
        expect(retry.request.body).toEqual(lost.request.body);
        retry.flush(placedOrder);
        // A placed order stays a success even if the new draft cannot be loaded.
        http.expectOne(DRAFT_URL).flush({}, { status: 503, statusText: 'Unavailable' });
        expect(page.error()).toBe('');
        expect(page.message()).toContain('Bestellung abgeschickt');
    });

    it('shows a draft that changed in the meantime and uses a new key for it', () => {
        const { page } = open(pastaDraft);
        page.submitOrder(null);
        const first = http.expectOne(ORDERS_URL);
        const changed = { ...pastaDraft.draft, version: 'v2', total: 50 };
        first.flush({ cart: changed }, { status: 409, statusText: 'Conflict' });
        expect(page.table()?.draft).toEqual(changed);
        expect(page.error()).toContain('inzwischen geändert');

        page.submitOrder(null);
        const second = http.expectOne(ORDERS_URL);
        expect(second.request.body.cartVersion).toBe('v2');
        expect(second.request.body.submissionKey).not.toBe(first.request.body.submissionKey);
        second.flush(
            { unavailableItems: ['Pasta'] },
            { status: 422, statusText: 'Unprocessable Entity' },
        );
        expect(page.error()).toContain('Zurzeit nicht möglich: Pasta');
    });
});
