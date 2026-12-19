import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, provideRouter, Router } from '@angular/router';
import { BehaviorSubject } from 'rxjs';
import { Feedback, FeedbackApi } from './feedback-api';
import { FeedbackPage } from './feedback-page';

const existingFeedback: Feedback = {
    id: 'feedback-1',
    rating: 4,
    text: 'Very friendly',
    createdAt: '2026-12-18T18:00:00Z',
    updatedAt: '2026-12-18T18:00:00Z',
};

describe('FeedbackPage', () => {
    let http: HttpTestingController;
    let fragments: BehaviorSubject<string | null>;

    beforeEach(() => {
        sessionStorage.clear();
        fragments = new BehaviorSubject<string | null>(null);
        TestBed.configureTestingModule({
            imports: [FeedbackPage],
            providers: [
                provideRouter([]),
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: ActivatedRoute, useValue: { fragment: fragments } },
            ],
        });
        http = TestBed.inject(HttpTestingController);
        vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    });

    afterEach(() => {
        http.verify();
        sessionStorage.clear();
    });

    async function openFeedback(token: string, entries: Feedback[]) {
        sessionStorage.setItem('gig.guest-access', token);
        const fixture = TestBed.createComponent(FeedbackPage);
        fixture.detectChanges();
        const request = http.expectOne('/api/feedback/current');
        expect(request.request.headers.get('Authorization')).toBe(`Bearer ${token}`);
        request.flush(entries);
        await vi.waitFor(() => expect(fixture.componentInstance.busy()).toBe(false));
        fixture.detectChanges();
        return fixture;
    }

    function button(element: HTMLElement, label: string) {
        return [...element.querySelectorAll('button')].find(
            (candidate) => candidate.textContent?.trim() === label,
        );
    }

    function submitForm(element: HTMLElement) {
        element.querySelector('form')!.dispatchEvent(new Event('submit'));
    }

    it('asks for the table QR code and does not call the API without access', async () => {
        const fixture = TestBed.createComponent(FeedbackPage);
        await fixture.whenStable();

        expect((fixture.nativeElement as HTMLElement).textContent).toContain('Scan the QR code');
        http.expectNone((request) => request.url.startsWith('/api/'));
    });

    it('stores the table token from the URL fragment and removes the fragment', async () => {
        const fixture = TestBed.createComponent(FeedbackPage);
        fixture.detectChanges();

        fragments.next('access=table-3');
        fixture.detectChanges();
        const request = http.expectOne('/api/feedback/current');
        expect(request.request.headers.get('Authorization')).toBe('Bearer table-3');
        expect(sessionStorage.getItem('gig.guest-access')).toBe('table-3');
        expect(TestBed.inject(Router).navigate).toHaveBeenCalled();
        request.flush([]);
        await vi.waitFor(() => expect(fixture.componentInstance.busy()).toBe(false));
    });

    it('shows the empty state and existing entries for the table', async () => {
        const empty = await openFeedback('table-1', []);
        expect((empty.nativeElement as HTMLElement).textContent).toContain(
            'You have not left feedback for this visit yet.',
        );

        const fixture = await openFeedback('table-1', [existingFeedback]);
        const element = fixture.nativeElement as HTMLElement;
        expect(element.textContent).toContain('4 / 5');
        expect(element.textContent).toContain('Very friendly');
    });

    it('creates feedback and resets the form', async () => {
        const fixture = await openFeedback('table-1', []);
        const page = fixture.componentInstance;
        const element = fixture.nativeElement as HTMLElement;

        page.values.set({ rating: 4, text: '  Very friendly  ' });
        fixture.detectChanges();
        submitForm(element);

        const request = http.expectOne('/api/feedback');
        expect(request.request.method).toBe('POST');
        expect(request.request.headers.get('Authorization')).toBe('Bearer table-1');
        expect(request.request.body).toEqual({ rating: 4, text: 'Very friendly' });
        request.flush({ ...existingFeedback, text: 'Very friendly' });

        await vi.waitFor(() => expect(page.entries().length).toBe(1));
        fixture.detectChanges();
        expect(page.message()).toContain('Thanks');
        expect(page.values()).toEqual({ rating: 5, text: '' });
        expect((element.querySelector('textarea') as HTMLTextAreaElement).value).toBe('');
    });

    it('sends null when the optional comment is blank', async () => {
        const fixture = await openFeedback('table-1', []);
        const page = fixture.componentInstance;

        page.values.set({ rating: 5, text: '   ' });
        fixture.detectChanges();
        submitForm(fixture.nativeElement);

        const request = http.expectOne('/api/feedback');
        expect(request.request.body).toEqual({ rating: 5, text: null });
        request.flush({ ...existingFeedback, rating: 5, text: null });
        await vi.waitFor(() => expect(page.entries().length).toBe(1));
    });

    it('edits an existing entry and shows the updated values', async () => {
        const fixture = await openFeedback('table-1', [existingFeedback]);
        const page = fixture.componentInstance;
        const element = fixture.nativeElement as HTMLElement;

        button(element, 'Edit')?.click();
        fixture.detectChanges();
        expect(page.editingId()).toBe('feedback-1');
        expect(page.values()).toEqual({ rating: 4, text: 'Very friendly' });

        page.values.set({ rating: 5, text: 'Even better' });
        fixture.detectChanges();
        submitForm(element);

        const request = http.expectOne('/api/feedback/feedback-1');
        expect(request.request.method).toBe('PUT');
        expect(request.request.body).toEqual({ rating: 5, text: 'Even better' });
        request.flush({ ...existingFeedback, rating: 5, text: 'Even better' });

        await vi.waitFor(() => expect(page.entries()[0].rating).toBe(5));
        fixture.detectChanges();
        expect(page.editingId()).toBeNull();
        expect(page.message()).toContain('updated');
        expect(element.textContent).toContain('5 / 5');
        expect(element.textContent).toContain('Even better');
    });

    it('closes the editor and shows a message when the edited entry was deleted elsewhere', async () => {
        const fixture = await openFeedback('table-1', [existingFeedback]);
        const page = fixture.componentInstance;
        const element = fixture.nativeElement as HTMLElement;

        button(element, 'Edit')?.click();
        fixture.detectChanges();
        page.values.set({ rating: 5, text: 'Even better' });
        fixture.detectChanges();
        submitForm(element);

        const update = http.expectOne('/api/feedback/feedback-1');
        expect(update.request.method).toBe('PUT');
        update.flush(
            { detail: 'Feedback not found.' },
            { status: 404, statusText: 'Not Found' },
        );

        const reload = await vi.waitFor(() => {
            const requests = http.match('/api/feedback/current');
            expect(requests).toHaveLength(1);
            return requests[0];
        });
        reload.flush([]);
        await vi.waitFor(() => expect(page.message()).toBe('This feedback was deleted.'));
        fixture.detectChanges();

        expect(page.editingId()).toBeNull();
        expect(page.entries()).toEqual([]);
        expect(page.values()).toEqual({ rating: 5, text: '' });
        expect(page.error()).toBe('');
        expect(element.textContent).toContain('Leave feedback');
        expect(button(element, 'Save changes')).toBeUndefined();
        expect(element.textContent).toContain('You have not left feedback for this visit yet.');
    });

    it('deletes an entry after confirmation by the guest', async () => {
        const fixture = await openFeedback('table-1', [existingFeedback]);
        const page = fixture.componentInstance;
        const element = fixture.nativeElement as HTMLElement;

        button(element, 'Delete')?.click();
        const request = http.expectOne('/api/feedback/feedback-1');
        expect(request.request.method).toBe('DELETE');
        expect(request.request.headers.get('Authorization')).toBe('Bearer table-1');
        request.flush(null, { status: 204, statusText: 'No Content' });

        await vi.waitFor(() => expect(page.entries().length).toBe(0));
        fixture.detectChanges();
        expect(page.message()).toContain('deleted');
        expect(element.textContent).toContain('You have not left feedback');
    });

    it('does not submit invalid ratings or text that is too long', async () => {
        const fixture = await openFeedback('table-1', []);
        const page = fixture.componentInstance;
        const element = fixture.nativeElement as HTMLElement;

        page.values.set({ rating: 0, text: 'Nice' });
        fixture.detectChanges();
        expect(page.fields().invalid()).toBe(true);
        submitForm(element);
        http.expectNone('/api/feedback');

        page.values.set({ rating: 5, text: 'a'.repeat(1001) });
        fixture.detectChanges();
        expect(page.fields().invalid()).toBe(true);
        submitForm(element);
        http.expectNone('/api/feedback');
    });

    it('shows a closed session error and clears entries', async () => {
        sessionStorage.setItem('gig.guest-access', 'closed-table');
        const fixture = TestBed.createComponent(FeedbackPage);
        fixture.detectChanges();

        http.expectOne('/api/feedback/current').flush(
            { detail: 'The dining session is closed.' },
            { status: 409, statusText: 'Conflict' },
        );
        await vi.waitFor(() => expect(fixture.componentInstance.busy()).toBe(false));
        fixture.detectChanges();

        const element = fixture.nativeElement as HTMLElement;
        expect(element.querySelector('[role=alert]')?.textContent).toContain(
            'The dining session is closed.',
        );
        expect(fixture.componentInstance.entries()).toEqual([]);
    });

    it('ignores a late response for the previous table after switching tables', async () => {
        sessionStorage.setItem('gig.guest-access', 'table-1');
        const fixture = TestBed.createComponent(FeedbackPage);
        fixture.detectChanges();
        const oldRequest = http.expectOne('/api/feedback/current');

        fragments.next('access=table-2');
        const newRequest = http.expectOne('/api/feedback/current');
        expect(newRequest.request.headers.get('Authorization')).toBe('Bearer table-2');
        newRequest.flush([existingFeedback]);
        await vi.waitFor(() => expect(fixture.componentInstance.entries().length).toBe(1));

        oldRequest.flush([]);
        await Promise.resolve();

        expect(fixture.componentInstance.entries().length).toBe(1);
        expect(sessionStorage.getItem('gig.guest-access')).toBe('table-2');
    });
});

describe('FeedbackApi', () => {
    let api: FeedbackApi;
    let http: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });
        api = TestBed.inject(FeedbackApi);
        http = TestBed.inject(HttpTestingController);
    });

    afterEach(() => http.verify());

    it('sends the guest token as bearer token for every call', () => {
        api.list('guest-token').subscribe();
        const list = http.expectOne('/api/feedback/current');
        expect(list.request.method).toBe('GET');
        expect(list.request.headers.get('Authorization')).toBe('Bearer guest-token');
        list.flush([]);

        const input = { rating: 4, text: 'Good' };
        api.create('guest-token', input).subscribe();
        const create = http.expectOne('/api/feedback');
        expect(create.request.method).toBe('POST');
        expect(create.request.headers.get('Authorization')).toBe('Bearer guest-token');
        expect(create.request.body).toEqual(input);
        create.flush(existingFeedback);

        api.update('guest-token', 'feedback-1', input).subscribe();
        const update = http.expectOne('/api/feedback/feedback-1');
        expect(update.request.method).toBe('PUT');
        expect(update.request.body).toEqual(input);
        update.flush(existingFeedback);

        api.remove('guest-token', 'feedback-1').subscribe();
        const remove = http.expectOne('/api/feedback/feedback-1');
        expect(remove.request.method).toBe('DELETE');
        expect(remove.request.headers.get('Authorization')).toBe('Bearer guest-token');
        remove.flush(null);
    });
});
