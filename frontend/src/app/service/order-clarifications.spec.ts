import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Clarification } from './clarification-api';
import { OrderClarifications } from './order-clarifications';
import { ServiceOrder } from './service-order-api';

const URL = '/api/service/orders/order-1/clarifications';
const item = { productId: 'p', extras: [], unitPrice: 10, total: 10, quantity: 1 };
const order: ServiceOrder = {
    order: {
        id: 'order-1',
        tableName: 'Tisch 1',
        source: 'QR',
        submittedAt: '2026-12-21T18:30:00Z',
        items: [
            { ...item, id: 'soup', name: 'Suppe', note: '' },
            { ...item, id: 'pasta', name: 'Pasta', note: 'Nicht so scharf' },
            { ...item, id: 'pizza', name: 'Pizza', note: 'Wie immer' },
        ],
        total: 30,
        currency: 'EUR',
    },
    receipt: null,
    amendments: [],
    clarifications: [],
};
const draft: Clarification = {
    id: 'c1',
    version: 3,
    sessionId: 's1',
    tableName: 'Tisch 1',
    itemId: 'pasta',
    productName: 'Pasta',
    note: 'Nicht so scharf',
    question: 'Wenig Chili?',
    status: 'DRAFT',
    author: 'Service',
    createdAt: '2026-12-21T18:40:00Z',
    sentBy: null,
    sentAt: null,
    reply: null,
    repliedAt: null,
    confirmedBy: null,
    confirmedAt: null,
};

describe('OrderClarifications', () => {
    let http: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });
        http = TestBed.inject(HttpTestingController);
    });
    afterEach(() => http.verify());

    function open(entry: ServiceOrder) {
        const fixture = TestBed.createComponent(OrderClarifications);
        fixture.componentRef.setInput('entry', entry);
        const changed = vi.fn();
        fixture.componentInstance.changed.subscribe(changed);
        fixture.detectChanges();
        const element = fixture.nativeElement as HTMLElement;
        const button = (label: string) =>
            [...element.querySelectorAll('button')].find(
                (candidate) => candidate.textContent?.trim() === label,
            )!;
        const click = (label: string) => {
            button(label).click();
            fixture.detectChanges();
        };
        const type = (text: string) => {
            const field = element.querySelector('textarea')!;
            field.value = text;
            field.dispatchEvent(new Event('input'));
            fixture.detectChanges();
        };
        return { fixture, element, changed, button, click, type };
    }

    it('saves an edited suggestion for the chosen item as a draft', () => {
        const page = open(order);
        page.click('Rückfrage stellen');
        const select = page.element.querySelector('select')!;
        expect([...select.options].map((option) => option.value)).toEqual(['pasta', 'pizza']);
        expect(select.value).toBe('pasta');
        page.click('Frage von KI vorschlagen');
        http.expectOne(`${URL}/suggestion`).flush({ question: 'Wenig Chili?' });
        page.fixture.detectChanges();
        select.value = 'pizza';
        select.dispatchEvent(new Event('input'));
        select.dispatchEvent(new Event('change'));
        page.fixture.detectChanges();
        expect(page.element.querySelector('textarea')!.value).toBe('');
        expect(page.button('Entwurf speichern').disabled).toBe(true);

        page.click('Frage von KI vorschlagen');
        expect(page.element.querySelector('textarea')!.readOnly).toBe(true);
        expect(select.disabled).toBe(true);
        expect(page.button('Entwurf speichern').disabled).toBe(true);
        const suggestion = http.expectOne(`${URL}/suggestion`);
        expect(suggestion.request.body).toEqual({ itemId: 'pizza' });
        suggestion.flush({ question: 'Was ist wie immer?' });
        page.fixture.detectChanges();
        expect(page.element.querySelector('textarea')!.value).toBe('Was ist wie immer?');
        expect(page.element.textContent).toContain('Bitte vor dem Speichern prüfen');

        page.type('Welchen Belag möchten Sie?');
        page.click('Entwurf speichern');
        const request = http.expectOne(URL);
        expect(request.request.body).toEqual({
            itemId: 'pizza',
            question: 'Welchen Belag möchten Sie?',
        });
        request.flush(draft);
        page.fixture.detectChanges();
        expect(page.changed).toHaveBeenCalledOnce();
        expect(page.element.querySelector('app-clarification-editor')).toBeNull();
    });

    it('keeps the own text when the AI is not available', () => {
        const page = open(order);
        page.click('Rückfrage stellen');
        page.type('Wie scharf?');
        page.click('Frage von KI vorschlagen');
        http.expectOne(`${URL}/suggestion`).flush(null, { status: 503, statusText: 'Unavailable' });
        page.fixture.detectChanges();
        expect(page.element.textContent).toContain('kein KI-Vorschlag möglich');
        expect(page.element.querySelector('textarea')!.value).toBe('Wie scharf?');
        expect(page.button('Entwurf speichern').disabled).toBe(false);

        page.type('  ');
        page.element.querySelector('textarea')!.dispatchEvent(new Event('blur'));
        page.fixture.detectChanges();
        expect(page.button('Entwurf speichern').disabled).toBe(true);
        expect(page.element.querySelector('[role=alert]')?.textContent).toContain('eine Frage');
    });

    it('edits, sends and deletes a draft in the version that is shown', () => {
        const page = open({ ...order, clarifications: [draft] });
        page.click('Rückfrage bearbeiten');
        page.click('Frage von KI vorschlagen');
        http.expectOne('/api/service/clarifications/c1/suggestion').flush({ question: 'Chili?' });
        page.fixture.detectChanges();
        page.type('Ohne Chili?');
        page.click('Entwurf speichern');
        const edit = http.expectOne('/api/service/clarifications/c1');
        expect(edit.request.method).toBe('PUT');
        expect(edit.request.body).toEqual({ version: 3, question: 'Ohne Chili?' });
        edit.flush(draft);
        page.fixture.detectChanges();

        page.click('Freigeben und senden');
        const send = http.expectOne('/api/service/clarifications/c1/send');
        expect(send.request.body).toEqual({ version: 3 });
        send.flush({ detail: 'Inzwischen geändert.' }, { status: 409, statusText: 'Conflict' });
        page.fixture.detectChanges();
        expect(page.element.querySelector('[role=alert]')?.textContent).toBe(
            'Inzwischen geändert.',
        );

        page.click('Rückfrage löschen');
        const remove = http.expectOne('/api/service/clarifications/c1?version=3');
        expect(remove.request.method).toBe('DELETE');
        remove.flush(null);
        expect(page.changed).toHaveBeenCalledTimes(2);
    });

    it('confirms the reply that is shown', () => {
        const page = open({
            ...order,
            clarifications: [
                {
                    ...draft,
                    status: 'ANSWERED',
                    reply: 'Gar kein Chili',
                    repliedAt: '2026-12-21T18:50:00Z',
                },
            ],
        });
        expect(page.element.textContent).toContain('Beantwortet');
        expect(page.element.textContent).toContain('Antwort: Gar kein Chili');
        page.click('Antwort bestätigen');
        const request = http.expectOne('/api/service/clarifications/c1/confirmation');
        expect(request.request.body).toEqual({ version: 3 });
        request.flush(draft);
        page.fixture.detectChanges();
        expect(page.element.textContent).toContain('Korrigiere die Bestellung');
        expect(page.changed).toHaveBeenCalledOnce();
    });

    it('only shows sent questions, and nothing for orders without notes', () => {
        const sent: Clarification = {
            ...draft,
            status: 'SENT',
            sentBy: 'Leitung',
            sentAt: '2026-12-21T18:45:00Z',
        };
        const { element } = open({ ...order, clarifications: [sent] });
        expect(element.textContent).toContain('Freigegeben von Leitung');
        expect(element.textContent).not.toContain('Rückfrage bearbeiten');

        const plain = open({ ...order, order: { ...order.order, items: [order.order.items[0]] } });
        expect(plain.element.textContent?.trim()).toBe('');
    });
});
