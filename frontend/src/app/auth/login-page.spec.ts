import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter, Router } from '@angular/router';
import { AuthService } from './auth-service';
import { LoginPage } from './login-page';

// Form validation, generic error message and safe redirect after login.
describe('LoginPage', () => {
    function page(returnUrl: string | null, login: () => Promise<unknown>) {
        TestBed.configureTestingModule({
            imports: [LoginPage],
            providers: [
                provideRouter([]),
                { provide: AuthService, useValue: { login: vi.fn(login) } },
                {
                    provide: ActivatedRoute,
                    useValue: {
                        snapshot: { queryParamMap: convertToParamMap(returnUrl ? { returnUrl } : {}) },
                    },
                },
            ],
        });
        const fixture = TestBed.createComponent(LoginPage);
        fixture.detectChanges();
        const router = TestBed.inject(Router);
        const navigate = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
        const auth = TestBed.inject(AuthService) as unknown as { login: ReturnType<typeof vi.fn> };
        return { component: fixture.componentInstance, navigate, auth };
    }

    it('does not call the server with invalid input', async () => {
        const { component, auth } = page(null, async () => null);
        component.values.set({ email: 'no-email', password: '' });

        await component.submit(new Event('submit'));

        expect(auth.login).not.toHaveBeenCalled();
    });

    it('returns to the requested in-app page after login', async () => {
        const { component, navigate, auth } = page('/admin/categories', async () => null);
        component.values.set({ email: 'manager@gig.local', password: 'secret' });

        await component.submit(new Event('submit'));

        expect(auth.login).toHaveBeenCalledWith('manager@gig.local', 'secret');
        expect(navigate).toHaveBeenCalledWith('/admin/categories');
    });

    it('ignores return URLs that leave the app', async () => {
        const { component, navigate } = page('//evil.example', async () => null);
        component.values.set({ email: 'manager@gig.local', password: 'secret' });

        await component.submit(new Event('submit'));

        expect(navigate).toHaveBeenCalledWith('/');
    });

    it('shows one generic error and clears the password when login fails', async () => {
        const { component } = page(null, () => Promise.reject(new Error('401')));
        component.values.set({ email: 'manager@gig.local', password: 'wrong' });

        await component.submit(new Event('submit'));

        expect(component.error()).toBe('E-Mail-Adresse oder Passwort ist falsch.');
        expect(component.values().password).toBe('');
    });
});
