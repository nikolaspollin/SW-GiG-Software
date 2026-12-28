import { Component, computed, inject, signal } from '@angular/core';
import { form, FormField, maxLength, required, validate } from '@angular/forms/signals';
import { firstValueFrom, type Observable } from 'rxjs';
import { AuthService } from '../auth/auth-service';
import { ROLE_LABELS, staffErrorMessage } from '../staff/staff-api';
import { AccountApi } from './account-api';
import { newPassword } from './password-rules';

const EMPTY_PASSWORDS = { current: '', next: '', repeated: '' };

/** Lets signed-in staff change their own name and password; roles are shown but only managers change them. */
@Component({
    selector: 'app-account-page',
    imports: [FormField],
    templateUrl: './account-page.html',
    styleUrls: ['../auth/login-page.css', './account-page.css'],
})
export class AccountPage {
    private readonly api = inject(AccountApi);
    private readonly auth = inject(AuthService);

    readonly user = this.auth.currentUser;
    readonly roleNames = computed(() =>
        (this.user()?.roles ?? []).map((role) => ROLE_LABELS[role]).join(', '),
    );
    readonly busy = signal(false);
    readonly message = signal('');
    readonly nameError = signal('');
    readonly passwordError = signal('');

    readonly nameValues = signal({ name: this.user()?.name ?? '' });
    readonly nameForm = form(this.nameValues, (path) => {
        required(path.name);
        maxLength(path.name, 120);
        validate(path.name, ({ value }) => (value().trim() ? null : { kind: 'blank' }));
    });

    readonly passwordValues = signal(EMPTY_PASSWORDS);
    readonly passwordForm = form(this.passwordValues, (path) => {
        required(path.current);
        validate(path.next, newPassword);
        validate(path.repeated, ({ value, valueOf }) =>
            value() === valueOf(path.next) ? null : { kind: 'different' },
        );
    });

    async saveName(event: Event) {
        event.preventDefault();
        if (this.nameForm().invalid()) return;
        await this.run(
            this.api.changeName(this.nameValues().name.trim()),
            async () => {
                // The header shows the name too, so the signed-in person is loaded again.
                await this.auth.refresh();
                this.message.set('Dein Name wurde gespeichert.');
            },
            this.nameError,
        );
    }

    async savePassword(event: Event) {
        event.preventDefault();
        if (this.passwordForm().invalid()) return;
        const { current, next } = this.passwordValues();
        await this.run(
            this.api.changePassword(current, next),
            async () => {
                this.passwordValues.set(EMPTY_PASSWORDS);
                // Otherwise the emptied fields would show errors right away.
                this.passwordForm().reset();
                this.message.set('Dein Passwort wurde geändert.');
            },
            this.passwordError,
        );
    }

    private async run(
        request: Observable<void>,
        onSuccess: () => Promise<void>,
        target: typeof this.nameError,
    ) {
        if (this.busy()) return;
        this.busy.set(true);
        this.message.set('');
        target.set('');
        try {
            await firstValueFrom(request);
            await onSuccess();
        } catch (error: unknown) {
            target.set(staffErrorMessage(error, 'Die Änderung konnte nicht gespeichert werden.'));
        } finally {
            this.busy.set(false);
        }
    }
}
