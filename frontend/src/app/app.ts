import { Component, inject } from '@angular/core';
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

    async logout() {
        await this.auth.logout();
        await this.router.navigate(['/login']);
    }
}
