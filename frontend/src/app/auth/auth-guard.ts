import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { StaffRole } from './auth-models';
import { AuthService } from './auth-service';

/** Opens a route only for signed-in staff with one of the given roles. */
export function roleGuard(...roles: StaffRole[]): CanActivateFn {
    return (_route, state) => {
        const auth = inject(AuthService);
        const router = inject(Router);

        if (!auth.signedIn()) {
            return router.createUrlTree(['/login'], { queryParams: { returnUrl: state.url } });
        }
        return auth.hasAnyRole(roles) ? true : router.createUrlTree(['/no-access']);
    };
}
