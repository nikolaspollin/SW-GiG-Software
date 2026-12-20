import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { Product } from '../cart/cart-api';
import { TableDraft } from './service-draft-api';
import { TableDraftPage } from './table-draft-page';

const DRAFT_URL = '/api/service/tables/s1/draft';

const pasta: Product = {
    id: 'pasta',
    name: 'Pasta',
    price: 12.5,
    active: true,
    available: true,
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

        click('Pasta hinzufügen');
        expect(element.querySelector('app-item-editor h2')?.textContent).toContain(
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
    });
});
