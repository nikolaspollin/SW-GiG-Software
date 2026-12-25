import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AmendmentListPage } from './amendment-list-page';

describe('AmendmentListPage', () => {
    it('searches by table, status and day', () => {
        TestBed.configureTestingModule({
            providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
        });
        const http = TestBed.inject(HttpTestingController);
        const nextRequest = () =>
            http.expectOne((request) => request.url === '/api/service/amendments');
        const empty = {
            content: [],
            page: { number: 0, size: 20, totalElements: 0, totalPages: 0 },
        };
        const fixture = TestBed.createComponent(AmendmentListPage);
        fixture.detectChanges();
        const first = nextRequest();
        expect(first.request.params.has('status')).toBe(false);
        first.flush(empty);
        fixture.detectChanges();
        expect(fixture.nativeElement.textContent).toContain('Keine passenden Korrekturen');

        fixture.componentInstance.filters.set({
            tableName: ' Tisch 1 ',
            status: 'PENDING',
            date: '2026-12-20',
            sort: 'createdAt,asc',
        });
        fixture.componentInstance.search(new Event('submit'));
        const { params } = nextRequest().request;
        expect(params.get('tableName')).toBe('Tisch 1');
        expect(params.get('status')).toBe('PENDING');
        expect(params.get('sort')).toBe('createdAt,asc');
        expect(params.get('from')).toBe(new Date(2026, 11, 20).toISOString());
        expect(params.get('until')).toBe(new Date(2026, 11, 21).toISOString());
    });
});
