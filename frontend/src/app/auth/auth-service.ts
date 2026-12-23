import { HttpClient } from '@angular/common/http';
import { computed, inject, Service, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { CurrentStaff, StaffRole } from './auth-models';

/** Keeps the signed-in staff member and talks to the session login of the backend. */
@Service()
export class AuthService {
    private readonly http = inject(HttpClient);
    private readonly root = '/api/auth';
    private readonly user = signal<CurrentStaff | null>(null);

    readonly currentUser = this.user.asReadonly();
    readonly signedIn = computed(() => this.user() !== null);

    hasAnyRole(roles: readonly StaffRole[]): boolean {
        const user = this.user();
        return !!user && roles.some((role) => user.roles.includes(role));
    }

    // A 401 only means "not signed in"; the response still delivers the CSRF cookie for the login form.
    async refresh(): Promise<CurrentStaff | null> {
        try {
            this.user.set(await firstValueFrom(this.http.get<CurrentStaff>(`${this.root}/me`)));
        } catch {
            this.user.set(null);
        }
        return this.user();
    }

    // Spring Security's form login expects form fields instead of JSON.
    // URLSearchParams also encodes '+' and '&', which may appear in passwords.
    async login(email: string, password: string): Promise<CurrentStaff | null> {
        const body = new URLSearchParams({ email, password }).toString();
        const headers = { 'Content-Type': 'application/x-www-form-urlencoded' };
        await firstValueFrom(this.http.post<void>(`${this.root}/login`, body, { headers }));
        return this.refresh();
    }

    async logout(): Promise<void> {
        try {
            await firstValueFrom(this.http.post<void>(`${this.root}/logout`, null));
        } finally {
            this.user.set(null);
            await this.refresh();
        }
    }

    forget(): void {
        this.user.set(null);
    }
}
