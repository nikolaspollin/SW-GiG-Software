import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import type { StaffMember, StaffPage as StaffResultPage } from './staff-api';
import { StaffPage } from './staff-page';

const anna: StaffMember = {
    id: 'staff-1',
    name: 'Anna Service',
    email: 'anna@gig.local',
    active: true,
    procurementContact: false,
    roles: ['SERVICE', 'BAR'],
    invitation: null,
    version: 0,
};

function page(content: StaffMember[], number = 0, totalPages = 1): StaffResultPage {
    return { content, page: { number, totalPages, totalElements: content.length } };
}

// Keeps the real API service, editor and dialog; only HTTP is mocked.
describe('StaffPage', () => {
    let http: HttpTestingController;
    let fixture: ComponentFixture<StaffPage>;
    let root: HTMLElement;

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [StaffPage],
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });

        http = TestBed.inject(HttpTestingController);
        fixture = TestBed.createComponent(StaffPage);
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

    async function answerList(result: StaffResultPage, query = 'name=&page=0') {
        // Reloads after saving start only once the previous request has settled.
        const request = await vi.waitFor(() => http.expectOne(`/api/staff?${query}`));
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

    it('lists staff with readable role names and status', async () => {
        await answerList(page([anna, { ...anna, id: 'staff-2', name: 'Old Bar', active: false }]));

        const [active, inactive] = root.querySelectorAll('article');
        expect(active.querySelector('h3')?.textContent).toBe('Anna Service');
        expect(active.textContent).toContain('Service, Schänke');
        expect(active.querySelector('.badge')?.textContent?.trim()).toBe('Aktiv');
        expect(inactive.querySelector('.badge')?.textContent?.trim()).toBe('Inaktiv');
        // Inactive people cannot be deactivated a second time.
        expect(() => button('Deaktivieren', inactive)).toThrow();
    });

    it('searches with filters and keeps them while paging', async () => {
        await answerList(page([anna]));

        setValue('.filters input', 'anna');
        setValue('.filters select', 'SERVICE');
        root.querySelector<HTMLFormElement>('.filters')!.dispatchEvent(
            new Event('submit', { cancelable: true }),
        );
        await answerList(page([anna], 0, 2), 'name=anna&page=0&role=SERVICE');

        button('Weiter').click();
        await answerList(page([anna], 1, 2), 'name=anna&page=1&role=SERVICE');
        expect(root.textContent).toContain('Seite 2 von 2');
    });

    it('shows the server message when the email already exists', async () => {
        await answerList(page([]));
        button('Neue Person').click();
        fixture.detectChanges();

        setValue('#staff-name', 'Anna');
        setValue('#staff-email', 'anna@gig.local');
        root.querySelector<HTMLInputElement>('label.check input')!.click();
        fixture.detectChanges();
        button('Person speichern').click();

        http.expectOne({ method: 'POST', url: '/api/staff' }).flush(
            { detail: 'Diese E-Mail-Adresse wird bereits verwendet.' },
            { status: 409, statusText: 'Conflict' },
        );
        await settle();

        expect(root.querySelector('[role="alert"]')?.textContent).toContain(
            'Diese E-Mail-Adresse wird bereits verwendet.',
        );
        expect(root.querySelector('app-staff-editor')).not.toBeNull();
    });

    it('tells whether the invitation of a new person was sent', async () => {
        await answerList(page([]));
        button('Neue Person').click();
        fixture.detectChanges();
        setValue('#staff-name', 'Anna');
        setValue('#staff-email', 'anna@gig.local');
        root.querySelector<HTMLInputElement>('label.check input')!.click();
        fixture.detectChanges();
        button('Person speichern').click();

        const invited: StaffMember = { ...anna, invitation: 'NOT_SENT' };
        const create = http.expectOne({ method: 'POST', url: '/api/staff' });
        expect(create.request.body).not.toHaveProperty('initialPassword');
        create.flush(invited);
        await answerList(page([invited]));

        expect(root.querySelector('[role="status"]')?.textContent).toContain(
            'Sende die Einladung mit „Einladung senden“.',
        );
        expect(root.querySelector('article')?.textContent).toContain('Einladung nicht gesendet');
    });

    it('sends the invitation again only to people without a password', async () => {
        await answerList(
            page([anna, { ...anna, id: 'staff-2', name: 'Ben', invitation: 'EXPIRED' }]),
        );
        const [withPassword, invited] = root.querySelectorAll('article');
        expect(() => button('Einladung senden', withPassword)).toThrow();
        expect(invited.textContent).toContain('Einladung abgelaufen');

        button('Einladung senden', invited).click();
        const sentAgain: StaffMember = { ...anna, id: 'staff-2', name: 'Ben', invitation: 'SENT' };
        http.expectOne({ method: 'POST', url: '/api/staff/staff-2/invitation' }).flush(sentAgain);
        await answerList(page([anna, sentAgain]));

        expect(root.querySelector('[role="status"]')?.textContent).toContain(
            'Die Einladung wurde an anna@gig.local gesendet.',
        );
    });

    it('reloads a person before editing and sends its current version', async () => {
        await answerList(page([anna]));
        button('Bearbeiten').click();
        http.expectOne('/api/staff/staff-1').flush({ ...anna, name: 'Anna Aktuell', version: 3 });
        await settle();

        button('Person speichern').click();
        const update = http.expectOne({ method: 'PUT', url: '/api/staff/staff-1' });
        expect(update.request.body).toMatchObject({ name: 'Anna Aktuell', version: 3 });
        update.flush(
            { detail: 'Das Konto wurde gerade von jemand anderem geändert. Bitte neu laden.' },
            { status: 409, statusText: 'Conflict' },
        );
        await settle();

        expect(root.querySelector('app-staff-editor')?.textContent).toContain('Bitte neu laden.');
    });

    it('shows the last existing page when the requested one is gone', async () => {
        await answerList(page([anna], 0, 2));
        button('Weiter').click();
        await answerList(page([{ ...anna, id: 'staff-21', name: 'Zoe' }], 1, 2), 'name=&page=1');

        button('Deaktivieren').click();
        fixture.detectChanges();
        button('Deaktivieren', root.querySelector('dialog')!).click();
        http.expectOne({ method: 'DELETE', url: '/api/staff/staff-21' }).flush(null);
        const gone = await vi.waitFor(() => http.expectOne('/api/staff?name=&page=1'));
        gone.flush(page([], 1, 1));
        await answerList(page([anna]));

        expect(root.querySelector('article h3')?.textContent).toBe('Anna Service');
    });

    it('deactivates after confirmation and reloads the current page', async () => {
        await answerList(page([anna]));

        button('Deaktivieren').click();
        fixture.detectChanges();
        const dialog = root.querySelector('dialog')!;
        expect(dialog.hasAttribute('open')).toBe(true);

        button('Deaktivieren', dialog).click();
        http.expectOne({ method: 'DELETE', url: '/api/staff/staff-1' }).flush(null);
        await answerList(page([{ ...anna, active: false }]));

        expect(dialog.hasAttribute('open')).toBe(false);
        expect(root.querySelector('[role="status"]')?.textContent).toContain(
            '„Anna Service“ wurde deaktiviert.',
        );
    });

    it('keeps the dialog open when the last manager would be deactivated', async () => {
        await answerList(page([{ ...anna, roles: ['MANAGER'] }]));

        button('Deaktivieren').click();
        fixture.detectChanges();
        const dialog = root.querySelector('dialog')!;
        button('Deaktivieren', dialog).click();
        http.expectOne({ method: 'DELETE', url: '/api/staff/staff-1' }).flush(
            { detail: 'Es muss mindestens eine aktive Person mit der Rolle Leitung bleiben.' },
            { status: 409, statusText: 'Conflict' },
        );
        await settle();

        expect(dialog.hasAttribute('open')).toBe(true);
        expect(dialog.textContent).toContain('Rolle Leitung bleiben');
    });
});
