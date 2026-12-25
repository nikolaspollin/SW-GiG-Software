import { provideHttpClient, type HttpRequest } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import type { Page } from '../service/service-draft-api';
import {
    type Assignee,
    type FollowUp,
    type FollowUpInput,
    type ManagedFeedback,
} from './feedback-admin-api';
import { FeedbackAdminPage } from './feedback-admin-page';

const service: Assignee = { id: 'staff-1', name: 'Demo Service' };
const secondService: Assignee = { id: 'staff-2', name: 'Eve Service' };

const openFollowUp: FollowUp = {
    id: 'follow-1',
    version: 0,
    feedbackId: 'feedback-1',
    tableName: 'Tisch 1',
    rating: 4,
    feedbackText: 'Lecker, aber langsam',
    assigneeId: service.id,
    assigneeName: service.name,
    status: 'OPEN',
    note: 'Küche fragen',
    dueDate: '2026-12-28',
    createdBy: 'Demo Manager',
    createdAt: '2026-12-25T10:00:00Z',
    updatedAt: '2026-12-25T10:00:00Z',
};

const feedback: ManagedFeedback = {
    id: 'feedback-1',
    tableName: 'Tisch 1',
    rating: 4,
    text: 'Lecker, aber langsam',
    createdAt: '2026-12-25T10:00:00Z',
    updatedAt: '2026-12-25T10:00:00Z',
    followUps: [openFollowUp],
};

function result<T>(
    content: T[],
    number = 0,
    totalPages = 1,
    totalElements = content.length,
): Page<T> {
    return { content, page: { number, size: 20, totalElements, totalPages } };
}

// Keeps the real API service, editor and dialog; only HTTP is mocked.
describe('FeedbackAdminPage', () => {
    let http: HttpTestingController;
    let fixture: ComponentFixture<FeedbackAdminPage>;
    let root: HTMLElement;

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [FeedbackAdminPage],
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });
        http = TestBed.inject(HttpTestingController);
        fixture = TestBed.createComponent(FeedbackAdminPage);
        root = fixture.nativeElement;
        fixture.detectChanges();

        // jsdom has no native modal behavior; focus and modality remain covered by browser tests.
        const dialog = root.querySelector('dialog')!;
        Object.defineProperties(dialog, {
            showModal: { value: () => dialog.setAttribute('open', ''), configurable: true },
            close: { value: () => dialog.removeAttribute('open'), configurable: true },
        });
    });

    afterEach(() => http.verify());

    async function settle() {
        await vi.waitFor(() => expect(fixture.componentInstance.busy()).toBe(false));
        fixture.detectChanges();
        await fixture.whenStable();
    }

    async function answerSearch(
        page: Page<ManagedFeedback>,
        check?: (request: HttpRequest<unknown>) => void,
    ) {
        const request = await vi.waitFor(() =>
            http.expectOne((candidate) => candidate.url === '/api/service/feedback'),
        );
        check?.(request.request);
        request.flush(page);
        await settle();
    }

    async function answerAssignees(assignees: Assignee[] = [service, secondService]) {
        const request = await vi.waitFor(() =>
            http.expectOne('/api/service/follow-ups/assignees'),
        );
        request.flush(assignees);
        await settle();
    }

    function button(label: string, scope: ParentNode = root): HTMLButtonElement {
        const found = [...scope.querySelectorAll('button')].find(
            (item) => item.textContent?.trim() === label,
        );
        if (!found) throw new Error(`Missing button: ${label}`);
        return found;
    }

    function buttonByLabel(label: string, scope: ParentNode = root): HTMLButtonElement {
        const found = [...scope.querySelectorAll('button')].find(
            (item) => item.getAttribute('aria-label') === label,
        );
        if (!found) throw new Error(`Missing button with label: ${label}`);
        return found;
    }

    function setValue(selector: string, value: string) {
        const input = root.querySelector<HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement>(
            selector,
        )!;
        input.value = value;
        input.dispatchEvent(new Event('input', { bubbles: true }));
        input.dispatchEvent(new Event('change', { bubbles: true }));
        fixture.detectChanges();
    }

    function submit(selector: string) {
        root.querySelector<HTMLFormElement>(selector)!.dispatchEvent(
            new Event('submit', { cancelable: true }),
        );
        fixture.detectChanges();
    }

    it('lists feedback with its follow-ups and searches with filters and paging', async () => {
        await answerSearch(result([feedback]));

        expect(root.textContent).toContain('Tisch 1');
        expect(root.textContent).toContain('4 / 5');
        expect(root.textContent).toContain('Lecker, aber langsam');
        expect(root.textContent).toContain('Offen');
        expect(root.textContent).toContain('Küche fragen');
        expect(root.textContent).toContain('Demo Service');
        expect(root.textContent).toContain('Fällig am 28.12.2026');

        setValue('.filters input[type="search"]', ' Tisch 1 ');
        const selects = root.querySelectorAll<HTMLSelectElement>('.filters select');
        selects[0].value = '5';
        selects[0].dispatchEvent(new Event('input', { bubbles: true }));
        selects[0].dispatchEvent(new Event('change', { bubbles: true }));
        selects[1].value = 'rating,asc';
        selects[1].dispatchEvent(new Event('input', { bubbles: true }));
        selects[1].dispatchEvent(new Event('change', { bubbles: true }));
        const dates = root.querySelectorAll<HTMLInputElement>('.filters input[type="date"]');
        for (const [index, value] of ['2026-12-01', '2026-12-20'].entries()) {
            dates[index].value = value;
            dates[index].dispatchEvent(new Event('input', { bubbles: true }));
            dates[index].dispatchEvent(new Event('change', { bubbles: true }));
        }
        fixture.detectChanges();
        submit('.filters');

        await answerSearch(result([feedback], 0, 2, 2), (request) => {
            expect(request.params.get('tableName')).toBe('Tisch 1');
            expect(request.params.get('rating')).toBe('5');
            expect(request.params.get('sort')).toBe('rating,asc');
            expect(request.params.get('from')).toBe(new Date(2026, 11, 1).toISOString());
            expect(request.params.get('until')).toBe(new Date(2026, 11, 21).toISOString());
            expect(request.params.get('page')).toBe('0');
        });

        button('Weiter').click();
        fixture.detectChanges();
        await answerSearch(result([], 1, 2, 2), (request) => {
            expect(request.params.get('page')).toBe('1');
            expect(request.params.get('tableName')).toBe('Tisch 1');
        });
        expect(root.textContent).toContain('Seite 2 von 2');
    });

    it('rejects an invalid date range before searching', async () => {
        await answerSearch(result([feedback]));

        const dates = root.querySelectorAll<HTMLInputElement>('.filters input[type="date"]');
        dates[0].value = '2026-12-20';
        dates[0].dispatchEvent(new Event('input', { bubbles: true }));
        dates[1].value = '2026-12-01';
        dates[1].dispatchEvent(new Event('input', { bubbles: true }));
        fixture.detectChanges();

        expect(root.textContent).toContain('Das Bis-Datum darf nicht vor dem Von-Datum liegen.');
        expect(button('Suchen').disabled).toBe(true);
    });

    it('creates a follow-up and reloads the current page', async () => {
        await answerSearch(result([{ ...feedback, followUps: [] }]));
        buttonByLabel('Maßnahme anlegen: Tisch 1, 4 von 5').click();
        fixture.detectChanges();
        await answerAssignees();

        expect(root.querySelector('#follow-up-editor-title')?.textContent).toContain(
            'Maßnahme anlegen',
        );
        const save = button('Maßnahme speichern');
        expect(save.disabled).toBe(true);

        setValue('#follow-up-due-date', '2026-12-30');
        setValue('#follow-up-note', '  Gast anrufen  ');
        expect(save.disabled).toBe(false);
        submit('form[aria-label="Maßnahme"]');

        const request = http.expectOne({
            method: 'POST',
            url: '/api/service/feedback/feedback-1/follow-ups',
        });
        expect(request.request.body).toEqual({
            assigneeId: service.id,
            status: 'OPEN',
            dueDate: '2026-12-30',
            note: 'Gast anrufen',
        } satisfies FollowUpInput);
        const created: FollowUp = {
            ...openFollowUp,
            id: 'follow-2',
            note: 'Gast anrufen',
            dueDate: '2026-12-30',
        };
        request.flush(created);
        await answerSearch(result([{ ...feedback, followUps: [created] }]));
        expect(root.querySelector('app-feedback-follow-up-editor')).toBeNull();
        expect(root.querySelector('[role="status"]')?.textContent).toContain('Maßnahme angelegt.');
        expect(root.textContent).toContain('Gast anrufen');
    });

    it('points out when there is no active service staff to assign', async () => {
        await answerSearch(result([{ ...feedback, followUps: [] }]));
        buttonByLabel('Maßnahme anlegen: Tisch 1, 4 von 5').click();
        fixture.detectChanges();
        await answerAssignees([]);

        expect(root.textContent).toContain('Es gibt keine aktive Servicekraft.');
        setValue('#follow-up-due-date', '2026-12-30');
        setValue('#follow-up-note', 'Gast anrufen');
        expect(button('Maßnahme speichern').disabled).toBe(true);
    });

    it('edits a follow-up with its current version and shows a stale conflict', async () => {
        await answerSearch(result([feedback]));
        buttonByLabel('Bearbeiten: Küche fragen').click();
        fixture.detectChanges();
        await answerAssignees();

        expect(root.querySelector('#follow-up-editor-title')?.textContent).toContain(
            'Maßnahme bearbeiten',
        );
        expect(
            root.querySelector<HTMLSelectElement>('#follow-up-assignee')?.value,
        ).toBe(service.id);
        expect(root.querySelector<HTMLInputElement>('#follow-up-due-date')?.value).toBe(
            '2026-12-28',
        );
        expect(root.querySelector<HTMLTextAreaElement>('#follow-up-note')?.value).toBe(
            'Küche fragen',
        );

        setValue('#follow-up-status', 'IN_PROGRESS');
        setValue('#follow-up-note', 'Nochmal fragen');
        submit('form[aria-label="Maßnahme"]');

        const stale = http.expectOne({ method: 'PUT', url: '/api/service/follow-ups/follow-1' });
        expect(stale.request.body).toEqual({
            version: 0,
            assigneeId: service.id,
            status: 'IN_PROGRESS',
            dueDate: '2026-12-28',
            note: 'Nochmal fragen',
        });
        stale.flush(
            { detail: 'Die Maßnahme wurde inzwischen geändert. Bitte aktualisieren und erneut bearbeiten.' },
            { status: 409, statusText: 'Conflict' },
        );
        await settle();

        expect(root.querySelector('app-feedback-follow-up-editor')).not.toBeNull();
        expect(root.querySelector('app-feedback-follow-up-editor [role="alert"]')?.textContent).toContain(
            'inzwischen geändert',
        );

        submit('form[aria-label="Maßnahme"]');
        const edited = http.expectOne({ method: 'PUT', url: '/api/service/follow-ups/follow-1' });
        const updated: FollowUp = {
            ...openFollowUp,
            version: 1,
            status: 'IN_PROGRESS',
            note: 'Nochmal fragen',
        };
        edited.flush(updated);
        await answerSearch(result([{ ...feedback, followUps: [updated] }]));

        expect(root.querySelector('app-feedback-follow-up-editor')).toBeNull();
        expect(root.querySelector('[role="status"]')?.textContent).toContain('Maßnahme gespeichert.');
        expect(root.textContent).toContain('In Arbeit');
        expect(root.textContent).toContain('Nochmal fragen');
    });

    it('cancels a follow-up after confirmation and keeps it on the feedback', async () => {
        await answerSearch(result([feedback]));
        buttonByLabel('Stornieren: Küche fragen').click();
        fixture.detectChanges();
        const dialog = root.querySelector('dialog')!;
        expect(dialog.hasAttribute('open')).toBe(true);
        expect(dialog.textContent).toContain('Küche fragen');

        button('Stornieren', dialog).click();
        const request = http.expectOne({ method: 'DELETE', url: '/api/service/follow-ups/follow-1' });
        const cancelled: FollowUp = { ...openFollowUp, version: 1, status: 'CANCELLED' };
        request.flush(cancelled);
        await answerSearch(result([{ ...feedback, followUps: [cancelled] }]));

        expect(dialog.hasAttribute('open')).toBe(false);
        expect(root.querySelector('[role="status"]')?.textContent).toContain('Maßnahme storniert.');
        expect(root.textContent).toContain('Storniert');
        expect(() => buttonByLabel('Bearbeiten: Küche fragen')).toThrow();
        expect(() => buttonByLabel('Stornieren: Küche fragen')).toThrow();
    });
});
