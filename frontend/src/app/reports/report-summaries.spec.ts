import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import type { ReportAiSummary, ReportSummaryPage } from './report-api';
import { ReportSummaries } from './report-summaries';

function summary(overrides: Partial<ReportAiSummary> = {}): ReportAiSummary {
    return {
        id: 'summary-1',
        version: 0,
        reportId: 'report-1',
        reportName: 'Abendvergleich',
        status: 'DRAFT',
        promptVersion: 'report-summary-v1',
        text: 'Insgesamt 2 Bestellungen, beide per QR-Code (100 %).',
        snapshot: {
            id: 'snapshot-1',
            reportVersion: 0,
            fromDate: '2026-12-10',
            untilDate: '2026-12-10',
            filters: [{ field: 'TABLE', value: 'Tisch 1' }],
            metrics: {
                orderCount: 2,
                qrOrders: 2,
                serviceOrders: 0,
                qrShare: 1,
                timedOrderCount: 2,
                averageDraftToSubmissionSeconds: 8,
                commonExtras: [],
                amendmentCount: 0,
                amendmentsByStatus: [],
            },
            createdAt: '2026-12-29T10:00:00Z',
        },
        createdAt: '2026-12-29T10:00:00Z',
        updatedAt: '2026-12-29T10:00:00Z',
        approvedAt: null,
        ...overrides,
    };
}

function page(content: ReportAiSummary[], number = 0, totalPages = 1): ReportSummaryPage {
    return { content, page: { number, totalPages, totalElements: content.length } };
}

// Keeps the real API service and delete dialog; only HTTP is mocked.
describe('ReportSummaries', () => {
    let http: HttpTestingController;
    let fixture: ComponentFixture<ReportSummaries>;
    let root: HTMLElement;

    beforeEach(async () => {
        TestBed.configureTestingModule({
            imports: [ReportSummaries],
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });
        http = TestBed.inject(HttpTestingController);
        fixture = TestBed.createComponent(ReportSummaries);
        fixture.componentRef.setInput('reportId', 'report-1');
        root = fixture.nativeElement;
        fixture.detectChanges();
        await fixture.whenStable();

        // jsdom has no native modal behavior; focus and modality remain covered by browser tests.
        for (const dialog of root.querySelectorAll('dialog')) {
            Object.defineProperties(dialog, {
                showModal: { value: () => dialog.setAttribute('open', ''), configurable: true },
                close: { value: () => dialog.removeAttribute('open'), configurable: true },
            });
        }
    });

    afterEach(() => http.verify());

    async function settle() {
        await vi.waitFor(() => expect(fixture.componentInstance.busy()).toBe(false));
        fixture.detectChanges();
        await fixture.whenStable();
    }

    async function answerList(
        result: ReportSummaryPage,
        expected: { query?: string; status?: string; page?: number } = {},
    ) {
        const request = await vi.waitFor(() =>
            http.expectOne((candidate) => {
                if (candidate.url !== '/api/report-summaries' || candidate.method !== 'GET')
                    return false;
                if (candidate.params.get('reportId') !== 'report-1') return false;
                if (
                    expected.query !== undefined &&
                    candidate.params.get('query') !== expected.query
                ) {
                    return false;
                }
                if (
                    expected.status !== undefined &&
                    candidate.params.get('status') !== expected.status
                ) {
                    return false;
                }
                return candidate.params.get('page') === String(expected.page ?? 0);
            }),
        );
        request.flush(result);
        await settle();
    }

    function button(label: string, scope: ParentNode = root): HTMLButtonElement {
        const found = [...scope.querySelectorAll('button')].find(
            (item) =>
                item.textContent?.trim() === label || item.getAttribute('aria-label') === label,
        );
        if (!found) throw new Error(`Missing button: ${label}`);
        return found;
    }

    function card(): HTMLElement {
        return root.querySelector<HTMLElement>('article.summary-card')!;
    }

    it('ignores a late response after switching reports', async () => {
        const first = http.expectOne((req) => req.params.get('reportId') === 'report-1');
        fixture.componentRef.setInput('reportId', 'report-2');
        fixture.detectChanges();
        const second = http.expectOne((req) => req.params.get('reportId') === 'report-2');
        second.flush(page([]));
        await settle();
        first.flush(page([summary()]));
        await settle();
        expect(root.querySelector('article.summary-card')).toBeNull();
    });

    it('lists summaries with status, snapshot range and filters', async () => {
        await answerList(
            page([
                summary(),
                summary({
                    id: 'summary-2',
                    status: 'APPROVED',
                    text: 'Freigegebene Zusammenfassung.',
                    approvedAt: '2026-12-29T11:00:00Z',
                }),
            ]),
        );

        const cards = root.querySelectorAll('article.summary-card');
        expect(cards.length).toBe(2);
        expect(cards[0].textContent).toContain('Entwurf');
        expect(cards[0].textContent).toContain('10.12.2026');
        expect(cards[0].textContent).toContain('Tisch: Tisch 1');
        expect(cards[0].textContent).toContain('Insgesamt 2 Bestellungen');
        expect(cards[0].querySelector('.badge')?.textContent?.trim()).toBe('Entwurf');
        expect(button('Bearbeiten', cards[0])).toBeTruthy();
        expect(button('Freigeben', cards[0])).toBeTruthy();
        expect(cards[1].querySelector('.badge')?.textContent?.trim()).toBe('Freigegeben');
        expect(cards[1].querySelector('button')?.textContent?.trim()).toBe('Löschen');
        expect(cards[1].textContent).not.toContain('Bearbeiten');
    });

    it('shows an empty state and still allows generating a summary', async () => {
        await answerList(page([]));
        expect(root.textContent).toContain('Noch keine KI-Zusammenfassung');

        button('Zusammenfassung vorschlagen').click();
        fixture.detectChanges();
        const request = http.expectOne('/api/reports/report-1/summaries');
        expect(request.request.method).toBe('POST');
        expect(root.textContent).toContain('Zusammenfassung wird erstellt');
        expect(button('Zusammenfassung vorschlagen').disabled).toBe(true);
        request.flush(summary());
        await answerList(page([summary()]));
        expect(root.textContent).toContain('KI-Zusammenfassung erstellt.');
        expect(root.textContent).toContain('Insgesamt 2 Bestellungen');
    });

    it('shows the AI error and keeps the existing summaries', async () => {
        await answerList(page([summary()]));
        button('Zusammenfassung vorschlagen').click();
        fixture.detectChanges();
        http.expectOne('/api/reports/report-1/summaries').flush(
            {
                detail: 'Die KI-Zusammenfassung ist derzeit nicht verfügbar. Die Auswertung bleibt unverändert.',
            },
            { status: 503, statusText: 'Service Unavailable' },
        );
        await settle();
        expect(root.querySelector('[role=alert]')?.textContent).toContain('nicht verfügbar');
        expect(root.textContent).toContain('Insgesamt 2 Bestellungen');
        expect(button('Zusammenfassung vorschlagen').disabled).toBe(false);
    });

    it('edits a draft, validates the text and saves the version', async () => {
        await answerList(page([summary()]));
        button('Bearbeiten').click();
        await fixture.whenStable();
        const textarea = card().querySelector<HTMLTextAreaElement>('textarea')!;
        expect(textarea.value).toBe(summary().text);

        textarea.value = '   ';
        textarea.dispatchEvent(new Event('input', { bubbles: true }));
        fixture.detectChanges();
        expect(button('Speichern').disabled).toBe(true);
        expect(card().textContent).toContain('nicht leer');

        textarea.value = 'Korrigierter Text mit 2 Bestellungen.';
        textarea.dispatchEvent(new Event('input', { bubbles: true }));
        fixture.detectChanges();
        button('Speichern').click();
        const request = http.expectOne('/api/report-summaries/summary-1');
        expect(request.request.method).toBe('PUT');
        expect(request.request.body).toEqual({
            version: 0,
            text: 'Korrigierter Text mit 2 Bestellungen.',
        });
        request.flush({ ...summary(), version: 1, text: 'Korrigierter Text mit 2 Bestellungen.' });
        await answerList(
            page([{ ...summary(), version: 1, text: 'Korrigierter Text mit 2 Bestellungen.' }]),
        );
        expect(root.textContent).toContain('Zusammenfassung gespeichert.');
        expect(root.textContent).toContain('Korrigierter Text mit 2 Bestellungen.');
    });

    it('shows a number mismatch on approval and reloads after approval', async () => {
        await answerList(page([summary()]));
        button('Freigeben').click();
        fixture.detectChanges();
        let request = http.expectOne('/api/report-summaries/summary-1/approve');
        expect(request.request.method).toBe('POST');
        expect(request.request.body).toEqual({ version: 0 });
        request.flush(
            {
                detail: 'Die Zusammenfassung passt nicht zu den Kennzahlen (99 %). Bitte korrigiere den Entwurf.',
            },
            { status: 409, statusText: 'Conflict' },
        );
        await settle();
        expect(root.querySelector('[role=alert]')?.textContent).toContain(
            'passt nicht zu den Kennzahlen',
        );
        expect(card().textContent).toContain('Entwurf');

        button('Freigeben').click();
        fixture.detectChanges();
        request = http.expectOne('/api/report-summaries/summary-1/approve');
        request.flush({
            ...summary(),
            status: 'APPROVED',
            version: 1,
            approvedAt: '2026-12-29T11:00:00Z',
        });
        await answerList(page([{ ...summary(), status: 'APPROVED', version: 1 }]));
        expect(root.textContent).toContain('Zusammenfassung freigegeben.');
        expect(card().querySelector('.badge')?.textContent?.trim()).toBe('Freigegeben');
    });

    it('deletes a summary only after confirming the dialog', async () => {
        await answerList(page([summary()]));
        button('Löschen', card()).click();
        fixture.detectChanges();
        await fixture.whenStable();
        const dialog = root.querySelector('dialog')!;
        expect(dialog.open).toBe(true);
        button('Abbrechen', dialog).click();
        fixture.detectChanges();
        expect(dialog.open).toBe(false);
        http.expectNone('/api/report-summaries/summary-1');

        button('Löschen', card()).click();
        fixture.detectChanges();
        await fixture.whenStable();
        button('Löschen', dialog).click();
        const request = http.expectOne(
            (candidate) => candidate.url === '/api/report-summaries/summary-1',
        );
        expect(request.request.method).toBe('DELETE');
        expect(request.request.params.get('version')).toBe('0');
        request.flush(null);
        await answerList(page([]));
        expect(root.textContent).toContain('Zusammenfassung gelöscht.');
        expect(root.textContent).toContain('Noch keine KI-Zusammenfassung');
    });

    it('searches with query and status and handles paging', async () => {
        await answerList(page([summary()]));
        const input = root.querySelector<HTMLInputElement>('.summary-filters input')!;
        input.value = 'QR';
        input.dispatchEvent(new Event('input', { bubbles: true }));
        const select = root.querySelector<HTMLSelectElement>('.summary-filters select')!;
        select.value = 'APPROVED';
        select.dispatchEvent(new Event('input', { bubbles: true }));
        select.dispatchEvent(new Event('change', { bubbles: true }));
        fixture.detectChanges();
        root.querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }));
        await answerList(page([summary({ status: 'APPROVED' })], 0, 2), {
            query: 'QR',
            status: 'APPROVED',
            page: 0,
        });
        expect(button('Weiter').disabled).toBe(false);
        button('Weiter').click();
        // The last remaining item was deleted elsewhere: an empty page 1 falls back to page 0.
        const secondPage = await vi.waitFor(() =>
            http.expectOne(
                (candidate) =>
                    candidate.url === '/api/report-summaries' &&
                    candidate.params.get('page') === '1',
            ),
        );
        secondPage.flush(page([], 1, 1));
        await answerList(page([summary()], 0, 1), { query: 'QR', status: 'APPROVED', page: 0 });
        expect(root.querySelector('nav.pagination')).toBeNull();
    });
});
