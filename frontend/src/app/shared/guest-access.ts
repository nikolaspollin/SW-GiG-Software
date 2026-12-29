import type { ActivatedRoute, Router } from '@angular/router';
import { distinctUntilChanged, map, tap } from 'rxjs';

export const GUEST_ACCESS_KEY = 'gig.guest-access';

// Store the QR token for guest pages in this tab, then remove it from the address bar.
export function observeGuestAccess(route: ActivatedRoute, router: Router) {
    return route.fragment.pipe(
        tap((fragment) => {
            const token = new URLSearchParams(fragment ?? '').get('access');
            if (!token) return;

            sessionStorage.setItem(GUEST_ACCESS_KEY, token);
            void router.navigate([], {
                relativeTo: route,
                fragment: undefined,
                queryParamsHandling: 'preserve',
                replaceUrl: true,
            });
        }),
        map(() => readGuestAccess()),
        distinctUntilChanged(),
    );
}

export function readGuestAccess(): string {
    return sessionStorage.getItem(GUEST_ACCESS_KEY) ?? '';
}

export function withGuestToken(token: string) {
    return { headers: { Authorization: `Bearer ${token}` } };
}
