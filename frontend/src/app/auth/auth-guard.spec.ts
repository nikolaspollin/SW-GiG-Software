import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, provideRouter, Router, RouterStateSnapshot, UrlTree } from '@angular/router';
import { roleGuard } from './auth-guard';
import { StaffRole } from './auth-models';
import { AuthService } from './auth-service';

// Route access decisions for signed-out, wrong-role and allowed staff.
describe('roleGuard', () => {
    function check(roles: StaffRole[] | null) {
        TestBed.configureTestingModule({
            providers: [
                provideRouter([]),
                {
                    provide: AuthService,
                    useValue: {
                        signedIn: () => roles !== null,
                        hasAnyRole: (wanted: StaffRole[]) => !!roles && wanted.some((r) => roles.includes(r)),
                    },
                },
            ],
        });
        const state = { url: '/admin/menus' } as RouterStateSnapshot;
        const result = TestBed.runInInjectionContext(() =>
            roleGuard('MANAGER')({} as ActivatedRouteSnapshot, state),
        );
        const router = TestBed.inject(Router);
        return result instanceof UrlTree ? router.serializeUrl(result) : result;
    }

    it('sends signed-out users to login and remembers the target', () => {
        expect(check(null)).toBe('/login?returnUrl=%2Fadmin%2Fmenus');
    });

    it('shows the no-access page for a missing role', () => {
        expect(check(['SERVICE'])).toBe('/no-access');
    });

    it('opens the route for a matching role', () => {
        expect(check(['SERVICE', 'MANAGER'])).toBe(true);
    });
});
