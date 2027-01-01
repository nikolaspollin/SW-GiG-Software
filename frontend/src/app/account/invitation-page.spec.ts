import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, provideRouter } from '@angular/router';
import { BehaviorSubject } from 'rxjs';
import { InvitationPage } from './invitation-page';

// Keeps the real API service; only HTTP and the link of the email are replaced.
describe('InvitationPage', () => {
    let http: HttpTestingController;
    let fixture: ComponentFixture<InvitationPage>;
    let root: HTMLElement;
    let fragment: BehaviorSubject<string | null>;

    function open(link: string | null) {
        fragment = new BehaviorSubject(link);
        TestBed.configureTestingModule({
            imports: [InvitationPage],
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                provideRouter([]),
                { provide: ActivatedRoute, useValue: { fragment } },
            ],
        });
        http = TestBed.inject(HttpTestingController);
        fixture = TestBed.createComponent(InvitationPage);
        root = fixture.nativeElement;
        fixture.detectChanges();
    }

    afterEach(() => http.verify());

    async function shows(text: string) {
        await vi.waitFor(() => {
            fixture.detectChanges();
            expect(root.textContent).toContain(text);
        });
    }

    function lookup(token: string) {
        const request = http.expectOne('/api/invitations/lookup');
        expect(request.request.body).toEqual({ token });
        return request;
    }

    function type(selector: string, value: string) {
        const input = root.querySelector<HTMLInputElement>(selector)!;
        input.value = value;
        input.dispatchEvent(new Event('input', { bubbles: true }));
        fixture.detectChanges();
    }

    function submit() {
        root.querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }));
        fixture.detectChanges();
    }

    it('saves the chosen password and leads to the login', async () => {
        open('token=secret');
        lookup('secret').flush({ name: 'Anna', email: 'anna@gig.local' });
        await shows('anna@gig.local');

        type('#invitation-password', 'my-own-password');
        type('#invitation-repeated', 'my-own-password');
        submit();
        const accept = http.expectOne('/api/invitations/acceptance');
        expect(accept.request.body).toEqual({ token: 'secret', password: 'my-own-password' });
        accept.flush(null);

        await shows('Dein Passwort ist gespeichert.');
        await vi.waitFor(() => expect(document.activeElement?.textContent).toContain('gespeichert'));
        expect(root.querySelector('a')?.getAttribute('href')).toBe('/login');
        expect(root.querySelector('form')).toBeNull();
    });

    it('does not send short, too long or different passwords', async () => {
        open('token=secret');
        lookup('secret').flush({ name: 'Anna', email: 'anna@gig.local' });
        await shows('anna@gig.local');

        type('#invitation-password', 'short');
        type('#invitation-repeated', 'other');
        submit();
        expect(root.textContent).toContain('mindestens 8 Zeichen lang');
        expect(root.textContent).toContain('Die Passwörter stimmen nicht überein.');

        // 40 characters, but 80 bytes: each umlaut takes two bytes.
        type('#invitation-password', 'ä'.repeat(40));
        type('#invitation-repeated', 'ä'.repeat(40));
        submit();
        expect(root.textContent).toContain('Das Passwort ist zu lang.');
        http.expectNone('/api/invitations/acceptance');
    });

    it('explains invalid and incomplete links instead of showing the form', async () => {
        open('token=used');
        lookup('used').flush(
            { detail: 'Der Einladungslink ist ungültig oder abgelaufen.' },
            { status: 404, statusText: 'Not Found' },
        );
        await shows('ungültig oder abgelaufen');
        expect(root.querySelector('form')).toBeNull();

        fragment.next(null);
        await shows('Der Einladungslink ist unvollständig.');
    });

    it('loads the new invitation when another link is opened in the same tab', async () => {
        open('token=first');
        lookup('first').flush({ name: 'Anna', email: 'anna@gig.local' });
        await shows('anna@gig.local');
        type('#invitation-password', 'typed-for-anna');

        fragment.next('token=second');
        lookup('second').flush({ name: 'Ben', email: 'ben@gig.local' });
        await shows('ben@gig.local');
        expect(root.textContent).not.toContain('anna@gig.local');
        expect(root.querySelector<HTMLInputElement>('#invitation-password')!.value).toBe('');
    });
});
