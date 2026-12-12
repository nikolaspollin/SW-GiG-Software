import { Component, inject, signal } from '@angular/core';
import { email, form, FormField, required } from '@angular/forms/signals';
import { ActivatedRoute, Router } from '@angular/router';
import { AuthService } from './auth-service';

interface LoginValues {
    email: string;
    password: string;
}

/** Lets staff sign in with email and password. */
@Component({
    selector: 'app-login-page',
    imports: [FormField],
    templateUrl: './login-page.html',
    styleUrl: './login-page.css',
})
export class LoginPage {
    private readonly auth = inject(AuthService);
    private readonly router = inject(Router);
    private readonly route = inject(ActivatedRoute);

    readonly busy = signal(false);
    readonly attempted = signal(false);
    readonly error = signal('');
    readonly values = signal<LoginValues>({ email: '', password: '' });

    readonly fields = form(this.values, (path) => {
        required(path.email);
        email(path.email);
        required(path.password);
    });

    async submit(event: Event) {
        event.preventDefault();
        this.attempted.set(true);
        if (this.busy() || this.fields().invalid()) return;

        this.busy.set(true);
        this.error.set('');
        try {
            const values = this.values();
            await this.auth.login(values.email.trim(), values.password);
            await this.router.navigateByUrl(this.safeReturnUrl());
        } catch {
            // Never reveal whether the email exists.
            this.error.set('E-Mail-Adresse oder Passwort ist falsch.');
            this.values.update((values) => ({ ...values, password: '' }));
        } finally {
            this.busy.set(false);
        }
    }

    // Only follow in-app paths so a crafted link cannot redirect to another site.
    private safeReturnUrl(): string {
        const url = this.route.snapshot.queryParamMap.get('returnUrl');
        return url?.startsWith('/') && !url.startsWith('//') && !url.startsWith('/login') ? url : '/';
    }
}
