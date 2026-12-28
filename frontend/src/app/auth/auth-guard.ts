import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { StaffRole } from './auth-models';
import { AuthService } from './auth-service';

/** Opens a route for any signed-in staff member. */
export const signedInGuard: CanActivateFn = (_route, state) => requireSignIn(state.url);

/** Opens a route only for signed-in staff with one of the given roles. */
export function roleGuard(...roles: StaffRole[]): CanActivateFn {
    return (_route, state) => {
        const access = requireSignIn(state.url);
        if (access !== true) return access;

        return inject(AuthService).hasAnyRole(roles)
            ? true
            : inject(Router).createUrlTree(['/no-access']);
    };
}

// Both guards share the login check and preserve the requested URL on redirect.
// A signed-in user can continue to the role check in roleGuard.
function requireSignIn(returnUrl: string) {
    return inject(AuthService).signedIn()
        ? true
        : inject(Router).createUrlTree(['/login'], { queryParams: { returnUrl } });
}
