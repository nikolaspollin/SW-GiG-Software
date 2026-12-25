import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import type { StaffRole } from '../auth/auth-models';
import { AuthService } from '../auth/auth-service';
import type { Page } from '../service/service-draft-api';
import type { FollowUp } from './feedback-admin-api';
import { FollowUpsPage } from './follow-ups-page';

const followUp: FollowUp = {
    id: 'follow-1',
    version: 1,
    feedbackId: 'feedback-1',
    tableName: 'Tisch 1',
    rating: 4,
    feedbackText: 'Lecker, aber langsam',
    assigneeId: 'staff-1',
    assigneeName: 'Demo Service',
    status: 'IN_PROGRESS',
    note: 'Küche fragen',
    dueDate: '2026-12-28',
    createdBy: 'Demo Manager',
    createdAt: '2026-12-25T10:00:00Z',
    updatedAt: '2026-12-25T10:00:00Z',
};

function result(content: FollowUp[]): Page<FollowUp> {
    return {
        content,
        page: { number: 0, size: 20, totalElements: content.length, totalPages: 1 },
    };
}

// Keeps the real API service; only HTTP and the signed-in role are mocked.
describe('FollowUpsPage', () => {
    let http: HttpTestingController;
    let fixture: ComponentFixture<FollowUpsPage>;
    let root: HTMLElement;

    function setup(role: StaffRole) {
        TestBed.configureTestingModule({
            imports: [FollowUpsPage],
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                {
                    provide: AuthService,
                    useValue: { hasAnyRole: (roles: StaffRole[]) => roles.includes(role) },
                },
            ],
        });
        http = TestBed.inject(HttpTestingController);
        fixture = TestBed.createComponent(FollowUpsPage);
        root = fixture.nativeElement;
        fixture.detectChanges();
    }

    afterEach(() => http.verify());

    async function settle() {
        await vi.waitFor(() => expect(fixture.componentInstance.busy()).toBe(false));
        fixture.detectChanges();
        await fixture.whenStable();
    }

    async function answerSearch(page: Page<FollowUp>, check?: (params: URLSearchParams) => void) {
        const request = await vi.waitFor(() =>
            http.expectOne((candidate) => candidate.url === '/api/service/follow-ups'),
        );
        check?.(new URLSearchParams(request.request.urlWithParams.split('?')[1] ?? ''));
        request.flush(page);
        await settle();
    }

    it('shows assigned follow-ups to service staff without manager filters', async () => {
        setup('SERVICE');
        await answerSearch(result([followUp]));

        expect(root.textContent).toContain(
            'Aufgaben aus dem Gästefeedback, die dir zugewiesen sind.',
        );
        expect(root.textContent).toContain('Küche fragen');
        expect(root.textContent).toContain('In Arbeit');
        expect(root.textContent).toContain('28.12.2026');
        expect(root.textContent).toContain('Demo Service');
        expect(root.textContent).toContain('Tisch 1 · 4 / 5');
        expect(root.textContent).toContain('„Lecker, aber langsam“');
        const options = [...root.querySelectorAll('.filters option')].map((option) => option.textContent?.trim());
        expect(options).toContain('Erledigt');
        expect(options).not.toContain('Storniert');
    });

    it('shows all follow-ups and cancelled filter to managers', async () => {
        setup('MANAGER');
        await answerSearch(result([{ ...followUp, status: 'CANCELLED' }]));

        expect(root.textContent).toContain('Alle Maßnahmen aus dem Gästefeedback.');
        expect(root.textContent).toContain('Storniert');
        const options = [...root.querySelectorAll('.filters option')].map((option) => option.textContent?.trim());
        expect(options).toContain('Storniert');

        const select = root.querySelector<HTMLSelectElement>('.filters select')!;
        select.value = 'DONE';
        select.dispatchEvent(new Event('input', { bubbles: true }));
        select.dispatchEvent(new Event('change', { bubbles: true }));
        fixture.detectChanges();
        root.querySelector<HTMLFormElement>('.filters')!.dispatchEvent(
            new Event('submit', { cancelable: true }),
        );
        fixture.detectChanges();
        await answerSearch(result([]), (params) => expect(params.get('status')).toBe('DONE'));

        expect(root.textContent).toContain('Keine passenden Maßnahmen gefunden.');
    });

    it('shows the server message when loading fails', async () => {
        setup('SERVICE');
        const request = await vi.waitFor(() =>
            http.expectOne((candidate) => candidate.url === '/api/service/follow-ups'),
        );
        request.flush(
            { detail: 'Die Maßnahmen konnten nicht geladen werden.' },
            { status: 503, statusText: 'Service Unavailable' },
        );
        await settle();

        expect(root.querySelector('[role="alert"]')?.textContent).toContain(
            'Die Maßnahmen konnten nicht geladen werden.',
        );
    });
});
