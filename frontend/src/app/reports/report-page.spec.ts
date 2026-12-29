import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import type { ReportMetrics, ReportPage as ReportResultPage, ReportSummary } from './report-api';
import { ReportPage } from './report-page';

const report: ReportSummary = {
    id: 'report-1',
    version: 0,
    name: 'Abendvergleich',
    fromDate: '2026-12-01',
    untilDate: '2026-12-07',
    filters: [
        { field: 'TABLE', value: 'Tisch 1' },
        { field: 'SOURCE', value: 'QR' },
    ],
    ownerName: 'Demo Manager',
    createdAt: '2026-12-25T10:00:00Z',
    updatedAt: '2026-12-25T10:00:00Z',
};

const metrics: ReportMetrics = {
    orderCount: 6,
    qrOrders: 4,
    serviceOrders: 2,
    qrShare: 2 / 3,
    timedOrderCount: 5,
    averageDraftToSubmissionSeconds: 8.5,
    commonExtras: [
        { name: 'Käse', quantity: 7, orders: 4 },
        { name: 'Sahne', quantity: 3, orders: 2 },
    ],
    amendmentCount: 3,
    amendmentsByStatus: [
        { status: 'PENDING', count: 1 },
        { status: 'APPLIED', count: 2 },
    ],
};

const emptyMetrics: ReportMetrics = {
    orderCount: 0,
    qrOrders: 0,
    serviceOrders: 0,
    qrShare: null,
    timedOrderCount: 0,
    averageDraftToSubmissionSeconds: null,
    commonExtras: [],
    amendmentCount: 0,
    amendmentsByStatus: [],
};

function page(content: ReportSummary[], number = 0, totalPages = 1): ReportResultPage {
    return { content, page: { number, totalPages, totalElements: content.length } };
}

// Keeps the real API service, editor, detail panel and dialog; only HTTP is mocked.
describe('ReportPage', () => {
    let http: HttpTestingController;
    let fixture: ComponentFixture<ReportPage>;
    let root: HTMLElement;

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [ReportPage],
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });

        http = TestBed.inject(HttpTestingController);
        fixture = TestBed.createComponent(ReportPage);
        root = fixture.nativeElement;
        fixture.detectChanges();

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
        // Opening the detail also loads its AI summaries.
        for (const request of http.match(
            (candidate) => candidate.url === '/api/report-summaries' && candidate.method === 'GET',
        )) {
            request.flush({ content: [], page: { number: 0, totalPages: 0, totalElements: 0 } });
        }
        fixture.detectChanges();
        await fixture.whenStable();
    }

    async function answerList(
        result: ReportResultPage,
        expected: { name?: string; sort?: string; page?: number } = {},
    ) {
        const request = await vi.waitFor(() =>
            http.expectOne((candidate) => {
                if (candidate.url !== '/api/reports' || candidate.method !== 'GET') return false;
                if (
                    expected.name !== undefined &&
                    candidate.params.get('name') !== expected.name
                ) {
                    return false;
                }
                if (
                    expected.sort !== undefined &&
                    candidate.params.get('sort') !== expected.sort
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
            (item) => item.textContent?.trim() === label,
        );
        if (!found) throw new Error(`Missing button: ${label}`);
        return found;
    }

    function setValue(selector: string, value: string) {
        const input = root.querySelector<HTMLInputElement | HTMLSelectElement>(selector)!;
        input.value = value;
        input.dispatchEvent(new Event('input', { bubbles: true }));
        input.dispatchEvent(new Event('change', { bubbles: true }));
        fixture.detectChanges();
    }

    it('lists reports with readable date range, filters and owner', async () => {
        await answerList(
            page([
                report,
                {
                    ...report,
                    id: 'report-2',
                    name: 'Einzeltag',
                    fromDate: '2026-12-24',
                    untilDate: '2026-12-24',
                    filters: [],
                },
            ]),
        );

        const [first, second] = root.querySelectorAll('article.report-card');
        expect(first.querySelector('h3')?.textContent).toBe('Abendvergleich');
        expect(first.textContent).toContain('01.12.2026 – 07.12.2026');
        expect(first.textContent).toContain('Tisch: Tisch 1 · Quelle: QR-Code');
        expect(first.textContent).toContain('Demo Manager');
        expect(second.textContent).toContain('24.12.2026');
        expect(second.textContent).toContain('Alle Bestellungen');
    });

    it('searches with name and sort and keeps them while paging', async () => {
        await answerList(page([report]), { name: '', sort: 'createdAt,desc' });

        setValue('.filters input', 'abend');
        setValue('.filters select', 'name,asc');
        root.querySelector<HTMLFormElement>('.filters')!.dispatchEvent(
            new Event('submit', { cancelable: true }),
        );
        await answerList(page([report], 0, 2), { name: 'abend', sort: 'name,asc', page: 0 });

        button('Weiter').click();
        await answerList(page([report], 1, 2), { name: 'abend', sort: 'name,asc', page: 1 });
        expect(root.textContent).toContain('Seite 2 von 2');
    });

    it('shows the calculated KPIs of a report', async () => {
        await answerList(page([report]));

        button('Anzeigen').click();
        http.expectOne({ method: 'GET', url: '/api/reports/report-1' }).flush({
            report,
            metrics,
        });
        await settle();

        const detail = root.querySelector('app-report-detail')!;
        expect(detail.textContent).toContain('Abendvergleich');
        expect(detail.textContent).toContain('01.12.2026 – 07.12.2026');
        expect(detail.textContent).toContain('Tisch: Tisch 1 · Quelle: QR-Code');
        expect(detail.textContent).toContain('4 per QR-Code, 2 durch den Service');
        expect(detail.textContent).toContain('67 %');
        expect(detail.textContent).toContain('4 von 6 Bestellungen');
        expect(detail.textContent).toContain('8,5 s');
        expect(detail.textContent).toContain('Durchschnitt aus 5 Bestellungen');
        expect(detail.textContent).toContain('Käse');
        expect(detail.textContent).toContain('7× in 4 Bestellungen');
        expect(detail.textContent).toContain('Sahne');
        expect(detail.textContent).toContain('Offen: 1');
        expect(detail.textContent).toContain('Angewendet: 2');

        button('Schließen', detail).click();
        fixture.detectChanges();
        expect(root.querySelector('app-report-detail')).toBeNull();
    });

    it('shows no data instead of zeros for an empty period', async () => {
        await answerList(page([report]));

        button('Anzeigen').click();
        http.expectOne({ method: 'GET', url: '/api/reports/report-1' }).flush({
            report,
            metrics: emptyMetrics,
        });
        await settle();

        const detail = root.querySelector('app-report-detail')!;
        expect(detail.textContent).toContain('Keine Daten im gewählten Zeitraum.');
        const values = [...detail.querySelectorAll('.value')].map((value) =>
            value.textContent?.trim(),
        );
        expect(values).toEqual([
            'Keine Daten',
            'Keine Daten',
            'Keine Daten',
            'Keine Daten',
            'Keine Daten',
        ]);
    });

    it('creates a report and sends its filters', async () => {
        await answerList(page([]));
        button('Neue Auswertung').click();
        fixture.detectChanges();

        setValue('#report-name', 'Q4');
        setValue('#report-from', '2026-10-01');
        setValue('#report-until', '2026-10-07');
        setValue('#report-table', 'Tisch 2');
        setValue('#report-source', 'SERVICE');
        button('Auswertung speichern').click();

        const post = http.expectOne({ method: 'POST', url: '/api/reports' });
        expect(post.request.body).toEqual({
            name: 'Q4',
            fromDate: '2026-10-01',
            untilDate: '2026-10-07',
            filters: [
                { field: 'TABLE', value: 'Tisch 2' },
                { field: 'SOURCE', value: 'SERVICE' },
            ],
        });
        post.flush({ ...report, id: 'report-9', name: 'Q4' });
        await answerList(page([{ ...report, id: 'report-9', name: 'Q4' }]));

        expect(root.querySelector('app-report-editor')).toBeNull();
        expect(root.querySelector('[role="status"]')?.textContent).toContain(
            'Auswertung gespeichert.',
        );
    });

    it('keeps the editor open when the report changed in the meantime', async () => {
        await answerList(page([report]));

        button('Bearbeiten').click();
        http.expectOne({ method: 'GET', url: '/api/reports/report-1' }).flush({
            report,
            metrics,
        });
        await settle();

        setValue('#report-name', 'Neuer Name');
        button('Auswertung speichern').click();
        const put = http.expectOne({ method: 'PUT', url: '/api/reports/report-1' });
        expect(put.request.body).toMatchObject({ name: 'Neuer Name', version: 0 });
        put.flush(
            { detail: 'Die Auswertung wurde inzwischen geändert. Bitte aktualisieren.' },
            { status: 409, statusText: 'Conflict' },
        );
        await settle();

        expect(root.querySelector('app-report-editor [role="alert"]')?.textContent).toContain(
            'inzwischen geändert',
        );
    });

    it('sends the shown report by email and confirms it', async () => {
        await answerList(page([report]));
        button('Anzeigen').click();
        http.expectOne({ method: 'GET', url: '/api/reports/report-1' }).flush({ report, metrics });
        await settle();

        button('Per E-Mail senden', root.querySelector('app-report-detail')!).click();
        fixture.detectChanges();
        const dialog = root.querySelector('app-report-send-dialog dialog')!;
        expect(dialog.hasAttribute('open')).toBe(true);
        expect(dialog.textContent).toContain('Abendvergleich');

        setValue('app-report-send-dialog input', 'manager@example.com');
        dialog.querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }));

        const request = http.expectOne({ method: 'POST', url: '/api/reports/report-1/send' });
        expect(request.request.body).toEqual({ recipient: 'manager@example.com', version: report.version });
        request.flush(null);
        await settle();

        expect(dialog.hasAttribute('open')).toBe(false);
        expect(root.querySelector('[role="status"]')?.textContent).toContain(
            'Auswertung an manager@example.com gesendet.',
        );
    });

    it('keeps the send dialog open on a failed mail and allows a retry', async () => {
        await answerList(page([report]));
        button('Anzeigen').click();
        http.expectOne({ method: 'GET', url: '/api/reports/report-1' }).flush({ report, metrics });
        await settle();

        button('Per E-Mail senden', root.querySelector('app-report-detail')!).click();
        fixture.detectChanges();
        const dialog = root.querySelector('app-report-send-dialog dialog')!;
        setValue('app-report-send-dialog input', 'manager@example.com');
        dialog.querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }));

        http.expectOne({ method: 'POST', url: '/api/reports/report-1/send' }).flush(
            { detail: 'Der E-Mail-Versand ist nicht eingerichtet.' },
            { status: 503, statusText: 'Service Unavailable' },
        );
        await settle();

        expect(dialog.hasAttribute('open')).toBe(true);
        expect(dialog.querySelector('[role="alert"]')?.textContent).toContain('nicht eingerichtet');
        expect(root.querySelector<HTMLInputElement>('app-report-send-dialog input')!.value).toBe(
            'manager@example.com',
        );

        dialog.querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }));
        http.expectOne({ method: 'POST', url: '/api/reports/report-1/send' }).flush(null);
        await settle();

        expect(dialog.hasAttribute('open')).toBe(false);
        expect(root.querySelector('[role="status"]')?.textContent).toContain(
            'Auswertung an manager@example.com gesendet.',
        );
    });

    it('deletes after confirmation and reloads the list', async () => {
        await answerList(page([report]));

        button('Löschen').click();
        fixture.detectChanges();
        const dialog = root.querySelector('app-delete-dialog dialog')!;
        expect(dialog.hasAttribute('open')).toBe(true);

        button('Löschen', dialog).click();
        http.expectOne({ method: 'DELETE', url: '/api/reports/report-1' }).flush(null);
        await answerList(page([]));

        expect(dialog.hasAttribute('open')).toBe(false);
        expect(root.querySelector('[role="status"]')?.textContent).toContain(
            '„Abendvergleich“ wurde gelöscht.',
        );
        expect(root.textContent).toContain('Keine Auswertungen gefunden.');
    });
});
