import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Page, TableSummary } from './service-draft-api';
import { TableListPage } from './table-list-page';

const twoPages: Page<TableSummary> = {
    content: [
        { sessionId: 's1', tableName: 'Tisch 1', servings: 3, updatedAt: '2026-12-20T18:00:00Z' },
        { sessionId: 's2', tableName: 'Tisch 2', servings: 0, updatedAt: null },
    ],
    page: { number: 0, size: 2, totalElements: 3, totalPages: 2 },
};

describe('TableListPage', () => {
    let http: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
        });
        http = TestBed.inject(HttpTestingController);
    });

    afterEach(() => http.verify());

    const nextRequest = () => http.expectOne((request) => request.url === '/api/service/tables');

    function open() {
        const fixture = TestBed.createComponent(TableListPage);
        fixture.detectChanges();
        nextRequest().flush(twoPages);
        fixture.detectChanges();
        return fixture;
    }

    it('links open tables to their draft', () => {
        const element = open().nativeElement as HTMLElement;
        const links = [...element.querySelectorAll('main ul a')];

        expect(links.map((link) => link.getAttribute('href'))).toEqual([
            '/service/tables/s1',
            '/service/tables/s2',
        ]);
        expect(links[0].textContent).toContain('3 Portionen im Entwurf');
        expect(links[1].textContent).toContain('Kein Entwurf');
    });

    it('searches whole local days and keeps the applied filters while paging', () => {
        const fixture = open();
        const page = fixture.componentInstance;

        page.filters.set({
            tableName: ' 1 ',
            date: '2026-12-20',
            withDraft: true,
            sort: 'updatedAt,desc',
        });
        page.search(new Event('submit'));
        const search = nextRequest();
        const params = search.request.params;
        expect(params.get('tableName')).toBe('1');
        expect(params.get('withDraft')).toBe('true');
        expect(params.get('sort')).toBe('updatedAt,desc');
        expect(params.get('from')).toBe(new Date(2026, 11, 20).toISOString());
        expect(params.get('until')).toBe(new Date(2026, 11, 21).toISOString());
        search.flush(twoPages);

        page.filters.update((filters) => ({ ...filters, tableName: 'not searched yet' }));
        fixture.detectChanges();
        const element = fixture.nativeElement as HTMLElement;
        const buttons = element.querySelectorAll<HTMLButtonElement>('nav button');
        expect(buttons[0].disabled).toBe(true);
        buttons[1].click();
        const second = nextRequest();
        expect(second.request.params.get('page')).toBe('1');
        expect(second.request.params.get('tableName')).toBe('1');
        second.flush({ ...twoPages, page: { ...twoPages.page, number: 1 } });
        fixture.detectChanges();
        expect(buttons[1].disabled).toBe(true);
    });

    it('returns to the first page when the requested one is gone', () => {
        const page = open().componentInstance;

        page.load(1);
        nextRequest().flush({
            content: [],
            page: { number: 1, size: 2, totalElements: 2, totalPages: 1 },
        });
        const first = nextRequest();
        expect(first.request.params.get('page')).toBe('0');
        first.flush(twoPages);
        expect(page.tables()).toEqual(twoPages);
    });

    it('shows an error instead of outdated tables', () => {
        const fixture = open();

        fixture.componentInstance.load(0);
        nextRequest().flush({}, { status: 503, statusText: 'Service Unavailable' });
        fixture.detectChanges();

        const element = fixture.nativeElement as HTMLElement;
        expect(element.querySelector('[role=alert]')?.textContent).toContain('nicht angebunden');
        expect(element.querySelector('main ul')).toBeNull();
    });
});
