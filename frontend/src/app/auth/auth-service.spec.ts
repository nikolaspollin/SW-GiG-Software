import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { CurrentStaff } from './auth-models';
import { AuthService } from './auth-service';

// Session handling against a mocked backend.
describe('AuthService', () => {
    const manager: CurrentStaff = {
        id: 'staff-1',
        name: 'Demo Manager',
        email: 'manager@gig.local',
        roles: ['MANAGER'],
    };
    let auth: AuthService;
    let http: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });
        auth = TestBed.inject(AuthService);
        http = TestBed.inject(HttpTestingController);
    });

    afterEach(() => http.verify());

    it('treats 401 from /me as signed out', async () => {
        const result = auth.refresh();
        http.expectOne('/api/auth/me').flush(null, { status: 401, statusText: 'Unauthorized' });

        expect(await result).toBeNull();
        expect(auth.signedIn()).toBe(false);
    });

    it('posts form fields on login and loads the current staff member', async () => {
        const result = auth.login('manager@gig.local', 'a+b&c');

        const login = http.expectOne('/api/auth/login');
        expect(login.request.method).toBe('POST');
        expect(login.request.headers.get('Content-Type')).toBe('application/x-www-form-urlencoded');
        expect(new URLSearchParams(login.request.body).get('password')).toBe('a+b&c');
        login.flush(null, { status: 204, statusText: 'No Content' });
        await Promise.resolve();
        http.expectOne('/api/auth/me').flush(manager);

        expect(await result).toEqual(manager);
        expect(auth.hasAnyRole(['MANAGER'])).toBe(true);
        expect(auth.hasAnyRole(['KITCHEN', 'BAR'])).toBe(false);
    });

    it('rejects a failed login and stays signed out', async () => {
        const result = auth.login('manager@gig.local', 'wrong');
        http.expectOne('/api/auth/login').flush(null, { status: 401, statusText: 'Unauthorized' });

        await expect(result).rejects.toBeTruthy();
        expect(auth.signedIn()).toBe(false);
    });

    it('clears the user on logout', async () => {
        const refreshed = auth.refresh();
        http.expectOne('/api/auth/me').flush(manager);
        await refreshed;

        const result = auth.logout();
        http.expectOne('/api/auth/logout').flush(null, { status: 204, statusText: 'No Content' });
        await Promise.resolve();
        http.expectOne('/api/auth/me').flush(null, { status: 401, statusText: 'Unauthorized' });
        await result;

        expect(auth.currentUser()).toBeNull();
    });
});
