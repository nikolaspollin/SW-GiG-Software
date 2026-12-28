import { Component, computed, inject } from '@angular/core';
import { Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { AuthService } from './auth/auth-service';

/** Provides the shared header and routed screen. */
@Component({
    imports: [RouterLink, RouterLinkActive, RouterOutlet],
    selector: 'app-root',
    styleUrl: './app.css',
    templateUrl: './app.html',
})
export class App {
    readonly auth = inject(AuthService);
    private readonly router = inject(Router);

    protected readonly staffHome = computed(() => {
        const roles = this.auth.currentUser()?.roles;
        if (!roles) return '/';
        if (roles.includes('MANAGER')) return '/admin/menus';
        if (roles.includes('SERVICE')) return '/service/tables';
        return '/preparation-tickets';
    });

    protected readonly guestHeaderTitle = computed(() => {
        // Read the active route again after each successful navigation.
        this.router.lastSuccessfulNavigation();
        let route = this.router.routerState.snapshot.root;
        while (route.firstChild) route = route.firstChild;

        return route.data['guestHeaderTitle'] as string | undefined;
    });

    async logout() {
        await this.auth.logout();
        await this.router.navigate(['/login']);
    }
}
