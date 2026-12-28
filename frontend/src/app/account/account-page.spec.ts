import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import type { CurrentStaff } from '../auth/auth-models';
import { AuthService } from '../auth/auth-service';
import { AccountPage } from './account-page';

const anna: CurrentStaff = {
    id: 'staff-1',
    name: 'Anna',
    email: 'anna@gig.local',
    roles: ['SERVICE', 'BAR'],
};

// Keeps the real API and auth services; only HTTP is mocked.
describe('AccountPage', () => {
    let http: HttpTestingController;
    let fixture: ComponentFixture<AccountPage>;
    let root: HTMLElement;

    beforeEach(async () => {
        TestBed.configureTestingModule({
            imports: [AccountPage],
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });
        http = TestBed.inject(HttpTestingController);
        const signedIn = TestBed.inject(AuthService).refresh();
        http.expectOne('/api/auth/me').flush(anna);
        await signedIn;

        fixture = TestBed.createComponent(AccountPage);
        root = fixture.nativeElement;
        fixture.detectChanges();
    });

    afterEach(() => http.verify());

    async function shows(text: string) {
        await vi.waitFor(() => {
            fixture.detectChanges();
            expect(root.textContent).toContain(text);
        });
    }

    function type(selector: string, value: string) {
        const input = root.querySelector<HTMLInputElement>(selector)!;
        input.value = value;
        input.dispatchEvent(new Event('input', { bubbles: true }));
        input.dispatchEvent(new Event('blur'));
        fixture.detectChanges();
    }

    function button(label: string) {
        return [...root.querySelectorAll('button')].find(
            (item) => item.textContent?.trim() === label,
        )!;
    }

    it('shows email and roles without offering to change them', () => {
        expect(root.textContent).toContain('anna@gig.local');
        expect(root.textContent).toContain('Service, Schänke');
        expect(root.querySelectorAll('input')).toHaveLength(4);
    });

    it('saves the name and refreshes the signed-in person', async () => {
        type('#account-name', ' Anna Neu ');
        button('Name speichern').click();
        const save = http.expectOne('/api/account/name');
        expect(save.request.body).toEqual({ name: 'Anna Neu' });
        save.flush(null);
        const me = await vi.waitFor(() => http.expectOne('/api/auth/me'));
        me.flush({ ...anna, name: 'Anna Neu' });

        await shows('Dein Name wurde gespeichert.');
        expect(TestBed.inject(AuthService).currentUser()?.name).toBe('Anna Neu');
    });

    it('changes the password and empties the fields', async () => {
        type('#account-current', 'old-password');
        type('#account-next', 'new-password');
        type('#account-repeated', 'other-password');
        expect(root.textContent).toContain('Die Passwörter stimmen nicht überein.');
        expect(button('Passwort ändern').disabled).toBe(true);

        type('#account-repeated', 'new-password');
        button('Passwort ändern').click();
        const save = http.expectOne('/api/account/password');
        expect(save.request.body).toEqual({
            currentPassword: 'old-password',
            newPassword: 'new-password',
        });
        save.flush(null);

        await shows('Dein Passwort wurde geändert.');
        expect(root.querySelector<HTMLInputElement>('#account-current')!.value).toBe('');
        expect(root.textContent).not.toContain('muss mindestens');
    });

    it('shows the message when the current password is wrong', async () => {
        type('#account-current', 'wrong');
        type('#account-next', 'new-password');
        type('#account-repeated', 'new-password');
        button('Passwort ändern').click();
        http.expectOne('/api/account/password').flush(
            { detail: 'Das aktuelle Passwort ist falsch.' },
            { status: 400, statusText: 'Bad Request' },
        );

        await shows('Das aktuelle Passwort ist falsch.');
    });
});
